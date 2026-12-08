package com.synk.service;

import com.synk.dto.request.AddReactionRequest;
import com.synk.entity.ChatReaction;
import com.synk.entity.Room;
import com.synk.entity.RoomChat;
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

/** 채팅 반응은 주소의 방에 속한 메시지에만 남길 수 있는지 검증한다. */
class ChatReactionAccessTest {

    private static final long MY_ROOM = 10L;
    private static final long OTHER_ROOM = 20L;

    private ChatReactionRepository chatReactionRepository;
    private ChatService service;

    @BeforeEach
    void setUp() {
        chatReactionRepository = mock(ChatReactionRepository.class);
        RoomRepository roomRepository = mock(RoomRepository.class);
        RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
        RoomChatRepository roomChatRepository = mock(RoomChatRepository.class);
        UserRepository userRepository = mock(UserRepository.class);

        User user = mock(User.class);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        Room myRoom = mock(Room.class);
        when(myRoom.getId()).thenReturn(MY_ROOM);
        Room otherRoom = mock(Room.class);
        when(otherRoom.getId()).thenReturn(OTHER_ROOM);
        when(roomRepository.findById(MY_ROOM)).thenReturn(Optional.of(myRoom));
        when(roomMemberRepository.existsByUserAndRoom(user, myRoom)).thenReturn(true);

        RoomChat mine = mock(RoomChat.class);
        when(mine.getRoom()).thenReturn(myRoom);
        RoomChat theirs = mock(RoomChat.class);
        when(theirs.getRoom()).thenReturn(otherRoom);
        when(roomChatRepository.findById(100L)).thenReturn(Optional.of(mine));
        when(roomChatRepository.findById(200L)).thenReturn(Optional.of(theirs));

        service = Mockito.mock(ChatService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "chatReactionRepository", chatReactionRepository);
        ReflectionTestUtils.setField(service, "roomRepository", roomRepository);
        ReflectionTestUtils.setField(service, "roomMemberRepository", roomMemberRepository);
        ReflectionTestUtils.setField(service, "roomChatRepository", roomChatRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static AddReactionRequest reaction() {
        AddReactionRequest request = mock(AddReactionRequest.class);
        when(request.getEmoji()).thenReturn("👍");
        return request;
    }

    @Test
    void 다른_방의_메시지에는_반응을_남길_수_없다() {
        AddReactionRequest request = reaction();

        CustomException e = assertThrows(CustomException.class,
                () -> service.addReaction(MY_ROOM, 200L, request));

        assertEquals(ErrorCode.INVALID_REQUEST, e.getErrorCode());
        verify(chatReactionRepository, never()).save(any(ChatReaction.class));
    }

    @Test
    void 내_방의_메시지에는_반응을_남길_수_있다() {
        service.addReaction(MY_ROOM, 100L, reaction());

        verify(chatReactionRepository).save(any(ChatReaction.class));
    }
}
