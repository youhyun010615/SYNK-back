package com.synk.service;

import com.synk.config.JwtProvider;
import com.synk.dto.request.AuthRequest;
import com.synk.dto.response.AuthResponse;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final JwtProvider jwtProvider;

    // final 이 아니라서 생성자 주입 대상이 아니다. (테스트에서 가짜 서버에 연결한 클라이언트로 바꿔 끼운다)
    private RestClient restClient = RestClient.create();

    @Value("${kakao.client-id}")
    private String kakaoClientId;

    @Value("${kakao.client-secret}")
    private String kakaoClientSecret;

    @Value("${google.client-id}")
    private String googleClientId;

    @Value("${google.client-secret}")
    private String googleClientSecret;

    @Transactional
    public AuthResponse kakaoLogin(AuthRequest request) {
        String accessToken = getKakaoAccessToken(request.getCode(), request.getRedirectUri());
        Map<String, Object> kakaoUser = getKakaoUserInfo(accessToken);

        String kakaoId = String.valueOf(required(kakaoUser.get("id"), "kakao id"));
        Map<String, Object> kakaoAccount = (Map<String, Object>) required(kakaoUser.get("kakao_account"), "kakao_account");
        Map<String, Object> profile = (Map<String, Object>) required(kakaoAccount.get("profile"), "kakao profile");
        String name = (String) profile.get("nickname");
        String profileImage = (String) profile.get("profile_image_url");
        String email = (String) kakaoAccount.get("email");

        return processLogin(User.AuthProvider.kakao, kakaoId, name, profileImage, email);
    }

    @Transactional
    public AuthResponse googleLogin(AuthRequest request) {
        String accessToken = getGoogleAccessToken(request.getCode(), request.getRedirectUri());
        Map<String, Object> googleUser = getGoogleUserInfo(accessToken);

        String googleId = (String) required(googleUser.get("sub"), "google sub");
        String name = (String) googleUser.get("name");
        String profileImage = (String) googleUser.get("picture");
        String email = (String) googleUser.get("email");

        return processLogin(User.AuthProvider.google, googleId, name, profileImage, email);
    }

    private AuthResponse processLogin(User.AuthProvider provider, String providerId,
                                      String name, String profileImage, String email) {
        Optional<User> existingUser = userRepository
                .findByAuthProviderAndAuthProviderId(provider, providerId);

        boolean isNewUser = existingUser.isEmpty();
        User user = existingUser.orElseGet(() ->
                userRepository.save(User.builder()
                        .authProvider(provider)
                        .authProviderId(providerId)
                        .name(name)
                        .profileImage(profileImage)
                        .email(email)
                        .build())
        );
        // 기존 유저인데 이메일이 비어있으면 이번 로그인에서 채워넣음 (JPA dirty checking)
        if (!isNewUser) {
            user.updateEmailIfAbsent(email);
        }

        String token = jwtProvider.generateToken(user.getId());
        String refreshToken = jwtProvider.generateRefreshToken(user.getId());

        return AuthResponse.builder()
                .token(token)
                .refreshToken(refreshToken)
                .isNewUser(isNewUser)
                .userId(user.getId())
                .name(user.getName())
                .profileImage(user.getProfileImage())
                .build();
    }

    private String getKakaoAccessToken(String code, String redirectUri) {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("grant_type", "authorization_code");
        params.add("client_id", kakaoClientId);
        params.add("client_secret", kakaoClientSecret);
        params.add("redirect_uri", redirectUri);
        params.add("code", code);

        Map<String, Object> response = callProvider("kakao", () -> restClient
                .post()
                .uri("https://kauth.kakao.com/oauth/token")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .body(params)
                .retrieve()
                .body(Map.class));

        return (String) required(response.get("access_token"), "kakao access_token");
    }

    private Map<String, Object> getKakaoUserInfo(String accessToken) {
        return callProvider("kakao", () -> restClient
                .get()
                .uri("https://kapi.kakao.com/v2/user/me")
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(Map.class));
    }

    private String getGoogleAccessToken(String code, String redirectUri) {
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("grant_type", "authorization_code");
        params.add("client_id", googleClientId);
        params.add("client_secret", googleClientSecret);
        params.add("redirect_uri", redirectUri);
        params.add("code", code);

        Map<String, Object> response = callProvider("google", () -> restClient
                .post()
                .uri("https://oauth2.googleapis.com/token")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .body(params)
                .retrieve()
                .body(Map.class));

        return (String) required(response.get("access_token"), "google access_token");
    }

    private Map<String, Object> getGoogleUserInfo(String accessToken) {
        return callProvider("google", () -> restClient
                .get()
                .uri("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(Map.class));
    }

    // 제공사가 요청을 거절(4xx)하면 로그인 실패(400)로 바꾼다. 5xx·네트워크 오류는 그대로 두어 서버 오류로 남긴다.
    // 원인은 WARN 으로 남긴다. (만료된 인가 코드인지, 비밀키 설정 오류인지 로그에서 구분할 수 있게)
    private Map<String, Object> callProvider(String provider, Supplier<Map> call) {
        Map<String, Object> body;
        try {
            body = call.get();
        } catch (HttpClientErrorException e) {
            log.warn("소셜 로그인 거절: provider={}, status={}, body={}",
                    provider, e.getStatusCode(), e.getResponseBodyAsString());
            throw new CustomException(ErrorCode.SOCIAL_LOGIN_FAILED);
        }
        required(body, provider + " 응답 본문");
        return body;
    }

    private static <T> T required(T value, String name) {
        if (value == null) {
            log.warn("소셜 로그인 응답에 필요한 값이 없음: {}", name);
            throw new CustomException(ErrorCode.SOCIAL_LOGIN_FAILED);
        }
        return value;
    }
}
