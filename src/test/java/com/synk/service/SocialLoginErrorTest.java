package com.synk.service;

import com.synk.config.JwtProvider;
import com.synk.dto.request.AuthRequest;
import com.synk.dto.response.AuthResponse;
import com.synk.entity.User;
import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import com.synk.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** 카카오·구글이 거절하거나 이상한 응답을 줄 때 500 이 아니라 알맞게 실패하는지 검증한다. (실제 외부 호출 없음) */
class SocialLoginErrorTest {

    private static final String KAKAO_TOKEN = "https://kauth.kakao.com/oauth/token";
    private static final String KAKAO_ME = "https://kapi.kakao.com/v2/user/me";
    private static final String GOOGLE_TOKEN = "https://oauth2.googleapis.com/token";
    private static final String GOOGLE_ME = "https://www.googleapis.com/oauth2/v3/userinfo";

    private UserRepository userRepository;
    private MockRestServiceServer server;
    private AuthService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();

        service = new AuthService(userRepository, new JwtProvider("test-secret-test-secret-test-secret-1234", 60_000L));
        ReflectionTestUtils.setField(service, "restClient", builder.build());
        ReflectionTestUtils.setField(service, "kakaoClientId", "id");
        ReflectionTestUtils.setField(service, "kakaoClientSecret", "secret");
        ReflectionTestUtils.setField(service, "googleClientId", "id");
        ReflectionTestUtils.setField(service, "googleClientSecret", "secret");
    }

    private static AuthRequest request() {
        AuthRequest request = new AuthRequest();
        ReflectionTestUtils.setField(request, "code", "auth-code");
        ReflectionTestUtils.setField(request, "redirectUri", "https://example.com/callback");
        return request;
    }

    private void respond(String url, String json) {
        server.expect(requestTo(url)).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private void assertLoginFailed(Runnable call) {
        CustomException e = assertThrows(CustomException.class, call::run);
        assertEquals(ErrorCode.SOCIAL_LOGIN_FAILED, e.getErrorCode());
        verifyNoInteractions(userRepository);
    }

    @Test
    void 카카오가_인가_코드를_거절하면_로그인_실패다() {
        server.expect(requestTo(KAKAO_TOKEN)).andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON).body("{\"error\":\"invalid_grant\"}"));

        assertLoginFailed(() -> service.kakaoLogin(request()));
    }

    @Test
    void 구글이_인가_코드를_거절하면_로그인_실패다() {
        server.expect(requestTo(GOOGLE_TOKEN)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertLoginFailed(() -> service.googleLogin(request()));
    }

    @Test
    void 카카오_응답에_프로필이_없으면_로그인_실패다() {
        respond(KAKAO_TOKEN, "{\"access_token\":\"t\"}");
        respond(KAKAO_ME, "{\"id\":123}");

        assertLoginFailed(() -> service.kakaoLogin(request()));
    }

    @Test
    void 사용자_식별값이_없으면_계정을_만들지_않는다() {
        respond(GOOGLE_TOKEN, "{\"access_token\":\"t\"}");
        respond(GOOGLE_ME, "{\"name\":\"이름만 있음\"}");

        assertLoginFailed(() -> service.googleLogin(request()));
    }

    @Test
    void 제공사_서버_오류는_사용자_잘못이_아니므로_그대로_둔다() {
        server.expect(requestTo(KAKAO_TOKEN)).andRespond(withServerError());

        assertThrows(HttpServerErrorException.class, () -> service.kakaoLogin(request()));
    }

    @Test
    void 정상_응답이면_기존처럼_로그인된다() {
        respond(KAKAO_TOKEN, "{\"access_token\":\"t\"}");
        respond(KAKAO_ME, "{\"id\":123,\"kakao_account\":{\"profile\":{\"nickname\":\"유저\"}}}");
        User user = mock(User.class);
        when(user.getId()).thenReturn(7L);
        when(userRepository.findByAuthProviderAndAuthProviderId(User.AuthProvider.kakao, "123"))
                .thenReturn(Optional.of(user));

        AuthResponse response = service.kakaoLogin(request());

        assertNotNull(response.getToken());
        assertNotNull(response.getRefreshToken());
        server.verify();
    }
}
