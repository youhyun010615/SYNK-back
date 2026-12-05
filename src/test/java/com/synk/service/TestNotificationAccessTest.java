package com.synk.service;

import com.synk.entity.Room;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.MissionRepository;
import com.synk.repository.MissionTemplateRepository;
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

/** 테스트 알림(미션 발동 + 푸시) API 는 방장만 쓸 수 있는지 검증한다. */
class TestNotificationAccessTest {

    private static final long OWNER_ID = 1L;
    private static final long OTHER_ID = 2L;

    private MissionTemplateRepository missionTemplateRepository;
    private MissionRepository missionRepository;
    private FcmService fcmService;
    private RoomService service;

    @BeforeEach
    void setUp() {
        RoomRepository roomRepository = mock(RoomRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        missionTemplateRepository = mock(MissionTemplateRepository.class);
        missionRepository = mock(MissionRepository.class);
        fcmService = mock(FcmService.class);

        User owner = mock(User.class);
        when(owner.getId()).thenReturn(OWNER_ID);
        User other = mock(User.class);
        when(other.getId()).thenReturn(OTHER_ID);
        when(userRepository.findById(OWNER_ID)).thenReturn(Optional.of(owner));
        when(userRepository.findById(OTHER_ID)).thenReturn(Optional.of(other));

        Room room = mock(Room.class);
        when(room.getOwner()).thenReturn(owner);
        when(roomRepository.findById(10L)).thenReturn(Optional.of(room));

        // 방장 확인을 통과하면 미션 후보를 조회한다. 후보가 없으면 기존처럼 MISSION_NOT_FOUND 로 끝난다.
        when(missionTemplateRepository.findByActiveTrueAndDescriptionNot(any())).thenReturn(List.of());

        service = Mockito.mock(RoomService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "roomRepository", roomRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "missionTemplateRepository", missionTemplateRepository);
        ReflectionTestUtils.setField(service, "missionRepository", missionRepository);
        ReflectionTestUtils.setField(service, "fcmService", fcmService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void loginAs(long userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(String.valueOf(userId), null, List.of()));
    }

    @Test
    void 방장이_아니면_거절하고_미션_생성과_푸시를_하지_않는다() {
        loginAs(OTHER_ID);

        CustomException e = assertThrows(CustomException.class, () -> service.sendTestNotification(10L));
        assertEquals(ErrorCode.ROOM_OWNER_REQUIRED, e.getErrorCode());
        verifyNoInteractions(missionTemplateRepository, missionRepository, fcmService);
    }

    @Test
    void 방장은_테스트_알림을_진행한다() {
        loginAs(OWNER_ID);

        CustomException e = assertThrows(CustomException.class, () -> service.sendTestNotification(10L));
        assertEquals(ErrorCode.MISSION_NOT_FOUND, e.getErrorCode());
        verify(missionTemplateRepository).findByActiveTrueAndDescriptionNot("튜토리얼");
    }
}
