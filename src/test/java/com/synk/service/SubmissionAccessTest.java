package com.synk.service;

import com.synk.entity.Mission;
import com.synk.entity.Room;
import com.synk.entity.Submission;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.MissionRepository;
import com.synk.repository.RoomMemberRepository;
import com.synk.repository.SubmissionRepository;
import com.synk.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 제출 영상·제출 현황 조회는 그 방의 멤버만 할 수 있는지 검증한다. (콜라주·앨범 조회와 같은 기준) */
class SubmissionAccessTest {

    private static final long MEMBER_ID = 1L;
    private static final long OUTSIDER_ID = 2L;

    private SubmissionRepository submissionRepository;
    private SubmissionService service;
    private Mission mission;
    private Submission submission;

    @BeforeEach
    void setUp() {
        submissionRepository = mock(SubmissionRepository.class);
        MissionRepository missionRepository = mock(MissionRepository.class);
        RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);
        UserRepository userRepository = mock(UserRepository.class);

        Room room = mock(Room.class);
        User member = mock(User.class);
        User outsider = mock(User.class);
        when(userRepository.findById(MEMBER_ID)).thenReturn(Optional.of(member));
        when(userRepository.findById(OUTSIDER_ID)).thenReturn(Optional.of(outsider));
        when(roomMemberRepository.existsByUserAndRoom(member, room)).thenReturn(true);
        when(roomMemberRepository.existsByUserAndRoom(outsider, room)).thenReturn(false);

        mission = mock(Mission.class, RETURNS_DEEP_STUBS);
        when(mission.getRoom()).thenReturn(room);
        when(mission.getDeadline()).thenReturn(LocalDateTime.now().plusMinutes(3));
        when(missionRepository.findById(20L)).thenReturn(Optional.of(mission));

        submission = mock(Submission.class, RETURNS_DEEP_STUBS);
        when(submission.getMission()).thenReturn(mission);
        when(submission.getUser()).thenReturn(member);
        when(submissionRepository.findById(30L)).thenReturn(Optional.of(submission));
        when(submissionRepository.findByMission(mission)).thenReturn(List.of());

        service = Mockito.mock(SubmissionService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "submissionRepository", submissionRepository);
        ReflectionTestUtils.setField(service, "missionRepository", missionRepository);
        ReflectionTestUtils.setField(service, "roomMemberRepository", roomMemberRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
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
    void 제출_영상은_방_멤버가_아니면_거절한다() {
        loginAs(OUTSIDER_ID);

        assertDenied(() -> service.getSubmission(30L));
    }

    @Test
    void 제출_현황은_방_멤버가_아니면_거절하고_제출을_조회하지_않는다() {
        loginAs(OUTSIDER_ID);

        assertDenied(() -> service.getSubmissionStatus(20L));
        verify(submissionRepository, never()).findByMission(any());
    }

    @Test
    void 방_멤버는_제출_영상을_조회할_수_있다() {
        loginAs(MEMBER_ID);
        when(submission.getVideoUrl()).thenReturn("https://example.com/v.mp4");

        assertEquals("https://example.com/v.mp4", service.getSubmission(30L).getVideoUrl());
    }

    @Test
    void 방_멤버는_제출_현황을_조회할_수_있다() {
        loginAs(MEMBER_ID);

        assertNotNull(service.getSubmissionStatus(20L));
        verify(submissionRepository).findByMission(mission);
    }
}
