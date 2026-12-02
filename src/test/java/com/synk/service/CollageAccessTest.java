package com.synk.service;

import com.synk.entity.Collage;
import com.synk.entity.Mission;
import com.synk.entity.Room;
import com.synk.entity.RoomMember;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.CollageRepository;
import com.synk.repository.MissionRepository;
import com.synk.repository.RoomMemberRepository;
import com.synk.repository.RoomRepository;
import com.synk.repository.SubmissionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 콜라주 조회는 그 방의 멤버만 할 수 있는지 검증한다. (앨범·SYNKLOG 조회와 같은 기준) */
class CollageAccessTest {

    private static final long MEMBER_ID = 1L;
    private static final long OUTSIDER_ID = 2L;
    private static final LocalDate DATE = LocalDate.of(2026, 12, 1);

    private CollageRepository collageRepository;
    private CollageService service;
    private Room room;
    private Mission mission;

    @BeforeEach
    void setUp() {
        collageRepository = mock(CollageRepository.class);
        RoomRepository roomRepository = mock(RoomRepository.class);
        MissionRepository missionRepository = mock(MissionRepository.class);
        RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
        SubmissionRepository submissionRepository = mock(SubmissionRepository.class);

        room = mock(Room.class);
        mission = mock(Mission.class);
        when(mission.getRoom()).thenReturn(room);

        User member = mock(User.class);
        when(member.getId()).thenReturn(MEMBER_ID);
        RoomMember membership = mock(RoomMember.class);
        when(membership.getUser()).thenReturn(member);

        when(roomRepository.findById(10L)).thenReturn(Optional.of(room));
        when(missionRepository.findById(20L)).thenReturn(Optional.of(mission));
        when(roomMemberRepository.findByRoom(room)).thenReturn(List.of(membership));
        when(collageRepository.findByRoomAndMission_Date(room, DATE)).thenReturn(List.of());
        when(collageRepository.findByMission(mission)).thenReturn(Optional.empty());

        service = Mockito.mock(CollageService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "collageRepository", collageRepository);
        ReflectionTestUtils.setField(service, "roomRepository", roomRepository);
        ReflectionTestUtils.setField(service, "missionRepository", missionRepository);
        ReflectionTestUtils.setField(service, "roomMemberRepository", roomMemberRepository);
        ReflectionTestUtils.setField(service, "submissionRepository", submissionRepository);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void loginAs(long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(String.valueOf(userId), null, List.of()));
    }

    private static void assertDenied(Runnable call) {
        CustomException e = assertThrows(CustomException.class, call::run);
        assertEquals(ErrorCode.ROOM_ACCESS_DENIED, e.getErrorCode());
    }

    @Test
    void 날짜별_콜라주는_방_멤버가_아니면_거절하고_조회하지_않는다() {
        loginAs(OUTSIDER_ID);

        assertDenied(() -> service.getCollagesForDate(10L, DATE));
        verify(collageRepository, never()).findByRoomAndMission_Date(any(), any());
    }

    @Test
    void 미션_콜라주는_방_멤버가_아니면_거절하고_조회하지_않는다() {
        loginAs(OUTSIDER_ID);

        assertDenied(() -> service.getCollageByMission(20L));
        verify(collageRepository, never()).findByMission(any());
    }

    @Test
    void 방_멤버는_날짜별_콜라주를_조회할_수_있다() {
        loginAs(MEMBER_ID);

        assertEquals(List.of(), service.getCollagesForDate(10L, DATE));
    }

    @Test
    void 방_멤버는_미션_콜라주_조회를_진행한다() {
        loginAs(MEMBER_ID);

        // 멤버 확인을 통과해 콜라주를 찾고, 콜라주가 아직 없으면 기존처럼 INVALID_REQUEST 다
        CustomException e = assertThrows(CustomException.class, () -> service.getCollageByMission(20L));
        assertEquals(ErrorCode.INVALID_REQUEST, e.getErrorCode());
        verify(collageRepository).findByMission(mission);
    }
}
