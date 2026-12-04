package com.synk.config;

import com.synk.repository.RoomMemberRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.security.Principal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    // 구독을 허용하는 유일한 토픽 형태. (간이 브로커는 /topic/** 같은 와일드카드 구독도 받아 주므로 정확히 일치해야 한다)
    private static final Pattern ROOM_TOPIC = Pattern.compile("^/topic/rooms/(\\d{1,18})$");

    private final JwtProvider jwtProvider;
    private final RoomMemberRepository roomMemberRepository;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor =
                        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

                if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
                    String authHeader = accessor.getFirstNativeHeader("Authorization");
                    if (authHeader != null && authHeader.startsWith("Bearer ")) {
                        String token = authHeader.substring(7);
                        if (jwtProvider.isValidAccessToken(token)) {
                            Long userId = jwtProvider.getUserId(token);
                            UsernamePasswordAuthenticationToken auth =
                                    new UsernamePasswordAuthenticationToken(
                                            userId, null,
                                            List.of(new SimpleGrantedAuthority("ROLE_USER")));
                            accessor.setUser(auth);
                        }
                    }
                }

                // 방 토픽 구독은 로그인한 그 방 멤버만 허용한다.
                // 거절 시 연결을 끊지 않고 이 구독만 무시한다. (홈 화면은 한 연결로 여러 방을 구독하므로)
                if (accessor != null && StompCommand.SUBSCRIBE.equals(accessor.getCommand())
                        && !canSubscribe(accessor.getUser(), accessor.getDestination())) {
                    log.warn("WebSocket 구독 거절: destination={}, user={}",
                            accessor.getDestination(), accessor.getUser() != null ? accessor.getUser().getName() : null);
                    return null;
                }
                return message;
            }
        });
    }

    boolean canSubscribe(Principal user, String destination) {
        if (user == null || destination == null) {
            return false;
        }
        Matcher matcher = ROOM_TOPIC.matcher(destination);
        if (!matcher.matches()) {
            return false;
        }
        try {
            Long userId = Long.parseLong(user.getName());
            Long roomId = Long.parseLong(matcher.group(1));
            return roomMemberRepository.existsByUser_IdAndRoom_Id(userId, roomId);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
