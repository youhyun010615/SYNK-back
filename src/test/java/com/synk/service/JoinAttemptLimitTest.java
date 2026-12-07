package com.synk.service;

import com.synk.dto.request.JoinRoomRequest;
import com.synk.entity.Room;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.RoomMemberRepository;
import com.synk.repository.RoomRepository;
import com.synk.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 틀린 초대 코드를 반복해서 넣으면 막히고, 정상 사용은 막히지 않는지 검증한다. */
class JoinAttemptLimitTest {

    /** 테스트에서 시간을 앞으로 돌릴 수 있는 시계 */
    static class MovableClock extends Clock {
        Instant now = Instant.parse("2026-12-07T00:00:00Z");

        void advance(Duration d) { now = now.plus(d); }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final MovableClock clock = new MovableClock();
    private RoomRepository roomRepository;
    private RoomService service;

    @BeforeEach
    void setUp() {
        roomRepository = mock(RoomRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        RoomMemberRepository roomMemberRepository = mock(RoomMemberRepository.class);

        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        Room room = mock(Room.class);
        when(roomRepository.findByCode(anyString())).thenReturn(Optional.empty());
        when(roomRepository.findByCode("GOOD2")).thenReturn(Optional.of(room));
        when(roomMemberRepository.existsByUserAndRoom(user, room)).thenReturn(true);

        service = Mockito.mock(RoomService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "roomRepository", roomRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "roomMemberRepository", roomMemberRepository);
        ReflectionTestUtils.setField(service, "joinAttemptLimiter", new JoinAttemptLimiter(clock));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private ErrorCode join(String code) {
        JoinRoomRequest request = mock(JoinRoomRequest.class);
        when(request.getCode()).thenReturn(code);
        return assertThrows(CustomException.class, () -> service.joinRoom(request)).getErrorCode();
    }

    private void failTimes(int n) {
        for (int i = 0; i < n; i++) {
            assertEquals(ErrorCode.INVALID_INVITE_CODE, join("WRONG"));
        }
    }

    @Test
    void 틀린_코드를_10번_넣으면_이후_시도는_코드를_조회하지_않고_거절한다() {
        failTimes(10);
        clearInvocations(roomRepository);

        assertEquals(ErrorCode.TOO_MANY_JOIN_ATTEMPTS, join("GOOD2"));
        verifyNoInteractions(roomRepository);
    }

    @Test
    void 존재하는_코드는_횟수에_포함하지_않는다() {
        failTimes(9);
        for (int i = 0; i < 20; i++) {
            assertEquals(ErrorCode.ROOM_ALREADY_JOINED, join("GOOD2"));
        }

        failTimes(1);
        assertEquals(ErrorCode.TOO_MANY_JOIN_ATTEMPTS, join("WRONG"));
    }

    @Test
    void 십분이_지나면_다시_시도할_수_있다() {
        failTimes(10);
        assertEquals(ErrorCode.TOO_MANY_JOIN_ATTEMPTS, join("WRONG"));

        clock.advance(Duration.ofMinutes(10));

        failTimes(1);
    }

    @Test
    void 스프링이_컴포넌트로_생성할_수_있다() {
        // 생성자가 두 개(운영용·테스트용)라, 스프링이 기본 생성자로 만드는지 확인한다
        new ApplicationContextRunner()
                .withUserConfiguration(JoinAttemptLimiter.class)
                .run(context -> assertNotNull(context.getBean(JoinAttemptLimiter.class)));
    }

    @Test
    void 제한은_사용자별로_따로_센다() {
        JoinAttemptLimiter limiter = new JoinAttemptLimiter(clock);
        for (int i = 0; i < JoinAttemptLimiter.MAX_FAILURES; i++) {
            assertTrue(limiter.tryAcquire(1L));
        }

        assertFalse(limiter.tryAcquire(1L));
        assertTrue(limiter.tryAcquire(2L));
    }
}
