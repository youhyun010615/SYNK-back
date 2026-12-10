package com.synk.service;

import com.synk.dto.request.UpdateProfileRequest;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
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
import static org.mockito.Mockito.*;

/** 프로필 수정 입력값이 올바를 때만 저장되고, 보내지 않은 항목은 그대로인지 검증한다. */
class ProfileUpdateValidationTest {

    private static final String OLD_IMAGE = "https://example.com/old.jpg";
    private static final String NEW_IMAGE = "https://example.com/new.jpg";

    private User user;
    private UserService service;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .authProvider(User.AuthProvider.kakao)
                .authProviderId("1")
                .name("기존이름")
                .profileImage(OLD_IMAGE)
                .build();
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        service = Mockito.mock(UserService.class, Mockito.CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("1", null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void update(String name, String profileImage) {
        UpdateProfileRequest request = mock(UpdateProfileRequest.class);
        when(request.getName()).thenReturn(name);
        when(request.getProfileImage()).thenReturn(profileImage);
        service.updateProfile(request);
    }

    private void assertRejected(String name, String profileImage, ErrorCode expected) {
        CustomException e = assertThrows(CustomException.class, () -> update(name, profileImage));
        assertEquals(expected, e.getErrorCode());
        assertEquals("기존이름", user.getName());
        assertEquals(OLD_IMAGE, user.getProfileImage());
    }

    @Test
    void 이름이_비었거나_너무_길면_거절한다() {
        assertRejected("", null, ErrorCode.INVALID_PROFILE_NAME);
        assertRejected("   ", null, ErrorCode.INVALID_PROFILE_NAME);
        assertRejected("가".repeat(51), null, ErrorCode.INVALID_PROFILE_NAME);
    }

    @Test
    void https가_아니거나_너무_긴_이미지_주소는_거절한다() {
        assertRejected(null, "아무 문자열", ErrorCode.INVALID_REQUEST);
        assertRejected(null, "javascript:alert(1)", ErrorCode.INVALID_REQUEST);
        assertRejected(null, "http://example.com/a.jpg", ErrorCode.INVALID_REQUEST);
        assertRejected(null, "https://example.com/" + "a".repeat(1000), ErrorCode.INVALID_REQUEST);
    }

    @Test
    void 하나라도_잘못되면_아무것도_바꾸지_않는다() {
        assertRejected("새이름", "잘못된 주소", ErrorCode.INVALID_REQUEST);
    }

    @Test
    void 올바른_값은_공백을_지워_저장한다() {
        update("  새이름  ", NEW_IMAGE);

        assertEquals("새이름", user.getName());
        assertEquals(NEW_IMAGE, user.getProfileImage());
    }

    @Test
    void 보내지_않은_항목은_그대로_둔다() {
        update("가".repeat(50), null);

        assertEquals("가".repeat(50), user.getName());
        assertEquals(OLD_IMAGE, user.getProfileImage());
    }
}
