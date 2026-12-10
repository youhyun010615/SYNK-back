// 유저 관련 비즈니스 로직
// 프로필 조회/수정, 알림 설정 변경, 회원 탈퇴를 처리

package com.synk.service;

import com.synk.dto.request.UpdateNotificationRequest;
import com.synk.dto.request.UpdateProfileRequest;
import com.synk.dto.response.UserResponse;
import com.synk.entity.User;
import com.synk.entity.UserFcmToken;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.UserFcmTokenRepository;
import com.synk.repository.UserRepository;
import com.synk.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserService {

    private static final int MAX_NAME_LENGTH = 50;
    private static final int MAX_IMAGE_URL_LENGTH = 1000; // users.profile_image 컬럼 길이

    private final UserRepository userRepository;
    private final UserFcmTokenRepository userFcmTokenRepository;

    @Transactional(readOnly = true)
    public UserResponse getMyProfile() {
        User user = getUser();
        return UserResponse.from(user);
    }

    @Transactional
    public void updateProfile(UpdateProfileRequest request) {
        User user = getUser();
        // 둘 다 검증한 뒤에 바꾼다. (하나라도 잘못되면 아무것도 바뀌지 않게)
        String name = validatedName(request.getName());
        String profileImage = validatedImageUrl(request.getProfileImage());
        user.updateProfile(name, profileImage);
    }

    // null 은 "바꾸지 않음". 값을 보냈다면 공백을 지우고 1~50자여야 한다.
    private static String validatedName(String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.strip();
        if (trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > MAX_NAME_LENGTH) {
            throw new CustomException(ErrorCode.INVALID_PROFILE_NAME);
        }
        return trimmed;
    }

    // null 은 "바꾸지 않음". 다른 멤버 화면에 이미지 주소로 쓰이므로 https 주소만 받는다.
    private static String validatedImageUrl(String url) {
        if (url == null) {
            return null;
        }
        if (!url.startsWith("https://") || url.length() > MAX_IMAGE_URL_LENGTH) {
            throw new CustomException(ErrorCode.INVALID_REQUEST);
        }
        return url;
    }

    @Transactional
    public void updateNotification(UpdateNotificationRequest request) {
        User user = getUser();
        user.updateAlertSettings(
                request.getMissionNotification() != null ? request.getMissionNotification() : user.isMissionAlert(),
                request.getResultNotification() != null ? request.getResultNotification() : user.isResultAlert(),
                request.getHighlightNotification() != null ? request.getHighlightNotification() : user.isHighlightAlert()
        );
    }

    @Transactional
    public void updateFcmToken(String fcmToken) {
        if (fcmToken == null || fcmToken.isBlank()) return;
        User user = getUser();

        // 같은 토큰(=같은 기기)이 이미 등록돼 있으면 소유자만 갱신, 없으면 새로 등록
        // (기기별로 따로 저장해서 한 유저가 여러 기기를 써도 서로 토큰을 안 덮어씀)
        userFcmTokenRepository.findByToken(fcmToken)
                .ifPresentOrElse(
                        existing -> existing.reassignTo(user),
                        () -> userFcmTokenRepository.save(UserFcmToken.builder()
                                .user(user)
                                .token(fcmToken)
                                .build())
                );
    }

    @Transactional
    public void withdraw() {
        User user = getUser();
        user.withdraw();
    }

    private User getUser() {
        Long userId = SecurityUtil.getCurrentUserId();
        return userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
    }
}

