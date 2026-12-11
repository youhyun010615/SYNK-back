package com.synk.service;

import com.synk.dto.request.UpdateRoomRequest;
import com.synk.entity.Room;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.RoomMemberRepository;
import com.synk.repository.RoomRepository;
import com.synk.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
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

/** 최대 인원을 현재 인원보다 적게 줄일 수 없는지 검증한다. */
class RoomMaxMembersTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 현재_인원보다_적게_설정하면_거절하고_바꾸지_않는다() {
        RoomRepository roomRepository = mock(RoomRepository.class);
        RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
        UserRepository userRepository = mock(UserRepository.class);

        User owner = mock(User.class);
        when(owner.getId()).thenReturn(1L);
        Room room = mock(Room.class);
        when(room.getOwner()).thenReturn(owner);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(roomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(roomMemberRepository.countByRoom(room)).thenReturn(4);

        RoomService service = Mockito.mock(RoomService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "roomRepository", roomRepository);
        ReflectionTestUtils.setField(service, "roomMemberRepository", roomMemberRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of()));

        UpdateRoomRequest request = mock(UpdateRoomRequest.class);
        when(request.getMaxMembers()).thenReturn(3);

        CustomException e = assertThrows(CustomException.class, () -> service.updateRoom(10L, request));

        assertEquals(ErrorCode.ROOM_MAX_BELOW_MEMBERS, e.getErrorCode());
        verify(room, never()).updateSettings(any(), any(), any(), any(), any(), any());
    }
}
