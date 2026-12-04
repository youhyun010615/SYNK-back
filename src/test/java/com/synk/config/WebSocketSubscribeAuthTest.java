package com.synk.config;

import com.synk.repository.RoomMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** WebSocket 방 토픽 구독은 로그인한 그 방 멤버만, 정확한 토픽 주소로만 할 수 있는지 검증한다. */
class WebSocketSubscribeAuthTest {

    private static final long MEMBER_ID = 1L;
    private static final long ROOM_ID = 10L;

    private RoomMemberRepository roomMemberRepository;
    private ChannelInterceptor interceptor;

    @BeforeEach
    void setUp() {
        roomMemberRepository = mock(RoomMemberRepository.class);
        when(roomMemberRepository.existsByUser_IdAndRoom_Id(anyLong(), anyLong())).thenReturn(false);
        when(roomMemberRepository.existsByUser_IdAndRoom_Id(MEMBER_ID, ROOM_ID)).thenReturn(true);

        WebSocketConfig config = new WebSocketConfig(
                new JwtProvider("test-secret-test-secret-test-secret-1234", 60_000L), roomMemberRepository);
        ChannelRegistration registration = new ChannelRegistration();
        config.configureClientInboundChannel(registration);
        List<ChannelInterceptor> interceptors = ReflectionTestUtils.invokeMethod(registration, "getInterceptors");
        interceptor = interceptors.get(0);
    }

    private Message<?> subscribe(Principal user, String destination) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setSubscriptionId("sub-0");
        accessor.setSessionId("s1");
        if (user != null) {
            accessor.setUser(user);
        }
        accessor.setLeaveMutable(true);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        return interceptor.preSend(message, mock(MessageChannel.class));
    }

    private static Principal user(long id) {
        return new UsernamePasswordAuthenticationToken(id, null, List.of());
    }

    @Test
    void 방_멤버는_자기_방_토픽을_구독할_수_있다() {
        assertNotNull(subscribe(user(MEMBER_ID), "/topic/rooms/" + ROOM_ID));
    }

    @Test
    void 로그인하지_않으면_구독할_수_없다() {
        assertNull(subscribe(null, "/topic/rooms/" + ROOM_ID));
    }

    @Test
    void 방_멤버가_아니면_구독할_수_없다() {
        assertNull(subscribe(user(2L), "/topic/rooms/" + ROOM_ID));
        assertNull(subscribe(user(MEMBER_ID), "/topic/rooms/99"));
    }

    @Test
    void 와일드카드나_다른_형태의_토픽은_구독할_수_없다() {
        assertNull(subscribe(user(MEMBER_ID), "/topic/rooms/*"));
        assertNull(subscribe(user(MEMBER_ID), "/topic/**"));
        assertNull(subscribe(user(MEMBER_ID), "/topic/rooms/" + ROOM_ID + "/x"));
        assertNull(subscribe(user(MEMBER_ID), "/topic/rooms/abc"));
    }
}
