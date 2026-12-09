package com.synk.service;

import com.synk.dto.request.AddReactionRequest;
import com.synk.dto.request.SendMessageRequest;
import com.synk.entity.ChatReaction;
import com.synk.entity.Room;
import com.synk.entity.RoomChat;
import com.synk.entity.RoomMember;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.ChatReactionRepository;
import com.synk.repository.RoomChatRepository;
import com.synk.repository.RoomMemberRepository;
import com.synk.repository.RoomRepository;
import com.synk.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 채팅 메시지 내용·반응 이모지가 형식에 맞을 때만 저장되는지 검증한다. (REST·WebSocket 경로 모두) */
class ChatInputValidationTest {

    private static final long ROOM_ID = 10L;

    private RoomChatRepository roomChatRepository;
    private ChatReactionRepository chatReactionRepository;
    private ChatService service;

    @BeforeEach
    void setUp() {
        roomChatRepository = mock(RoomChatRepository.class);
        chatReactionRepository = mock(ChatReactionRepository.class);
        RoomRepository roomRepository = mock(RoomRepository.class);
        RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
        UserRepository userRepository = mock(UserRepository.class);

        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        Room room = mock(Room.class);
        when(room.getId()).thenReturn(ROOM_ID);
        when(room.isPushEnabled()).thenReturn(false);
        when(roomRepository.findById(ROOM_ID)).thenReturn(Optional.of(room));

        RoomMember member = mock(RoomMember.class);
        when(roomMemberRepository.findByUserAndRoom(user, room)).thenReturn(Optional.of(member));
        when(roomMemberRepository.existsByUserAndRoom(user, room)).thenReturn(true);

        RoomChat saved = mock(RoomChat.class);
        when(saved.getRoom()).thenReturn(room);
        when(roomChatRepository.save(any(RoomChat.class))).thenReturn(saved);
        when(roomChatRepository.findById(100L)).thenReturn(Optional.of(saved));

        service = Mockito.mock(ChatService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "roomChatRepository", roomChatRepository);
        ReflectionTestUtils.setField(service, "chatReactionRepository", chatReactionRepository);
        ReflectionTestUtils.setField(service, "roomRepository", roomRepository);
        ReflectionTestUtils.setField(service, "roomMemberRepository", roomMemberRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "messagingTemplate",
                mock(org.springframework.messaging.simp.SimpMessagingTemplate.class));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static SendMessageRequest message(String content) {
        SendMessageRequest request = mock(SendMessageRequest.class);
        when(request.getContent()).thenReturn(content);
        return request;
    }

    private static AddReactionRequest reaction(String emoji) {
        AddReactionRequest request = mock(AddReactionRequest.class);
        when(request.getEmoji()).thenReturn(emoji);
        return request;
    }

    private void assertMessageRejected(String content) {
        SendMessageRequest request = message(content);

        CustomException rest = assertThrows(CustomException.class, () -> service.sendMessage(ROOM_ID, request));
        CustomException socket = assertThrows(CustomException.class, () -> service.sendMessageViaSocket(ROOM_ID, 1L, request));

        assertEquals(ErrorCode.CHAT_MESSAGE_INVALID, rest.getErrorCode());
        assertEquals(ErrorCode.CHAT_MESSAGE_INVALID, socket.getErrorCode());
        verify(roomChatRepository, never()).save(any());
    }

    @Test
    void 내용이_없거나_공백이면_거절한다() {
        assertMessageRejected(null);
        assertMessageRejected("");
        assertMessageRejected("   \n ");
    }

    @Test
    void 너무_긴_메시지는_거절한다() {
        assertMessageRejected("가".repeat(2001));
    }

    @Test
    void 정상_메시지는_REST와_WebSocket_모두_저장된다() {
        service.sendMessage(ROOM_ID, message("안녕"));
        service.sendMessageViaSocket(ROOM_ID, 1L, message("가".repeat(2000)));

        verify(roomChatRepository, times(2)).save(any(RoomChat.class));
    }

    @Test
    void 이모지가_비었거나_너무_길면_거절한다() {
        for (String bad : new String[]{null, "", "  ", "a".repeat(11)}) {
            AddReactionRequest request = reaction(bad);
            CustomException e = assertThrows(CustomException.class, () -> service.addReaction(ROOM_ID, 100L, request));
            assertEquals(ErrorCode.INVALID_REQUEST, e.getErrorCode());
        }
        verify(chatReactionRepository, never()).save(any(ChatReaction.class));
    }

    @Test
    void 일반_이모지는_저장된다() {
        service.addReaction(ROOM_ID, 100L, reaction("👍"));
        service.addReaction(ROOM_ID, 100L, reaction("👨‍👩‍👧‍👦")); // 가족 이모지: UTF-16 11칸, 코드포인트 7개

        verify(chatReactionRepository, times(2)).save(any(ChatReaction.class));
    }
}
