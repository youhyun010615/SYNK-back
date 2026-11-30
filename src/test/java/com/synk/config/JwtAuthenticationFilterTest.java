package com.synk.config;

import com.synk.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** 액세스 토큰만 API 인증에 쓰이고, 리프레시 토큰은 인증에 쓰일 수 없는지 검증한다. */
class JwtAuthenticationFilterTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";

    private JwtProvider jwtProvider;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtProvider = new JwtProvider(SECRET, 60_000L);
        filter = new JwtAuthenticationFilter(jwtProvider, mock(UserRepository.class));
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authenticate(String bearerToken) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (bearerToken != null) {
            request.addHeader("Authorization", "Bearer " + bearerToken);
        }
        filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Test
    void 액세스_토큰은_인증된다() throws Exception {
        Authentication auth = authenticate(jwtProvider.generateToken(7L));

        assertNotNull(auth);
        assertEquals("7", ((org.springframework.security.core.userdetails.UserDetails) auth.getPrincipal()).getUsername());
    }

    @Test
    void 리프레시_토큰은_인증되지_않는다() throws Exception {
        assertNull(authenticate(jwtProvider.generateRefreshToken(7L)));
    }

    @Test
    void type_클레임이_없는_예전_액세스_토큰은_계속_인증된다() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes());
        String legacy = Jwts.builder()
                .subject("7")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000L))
                .signWith(key)
                .compact();

        assertNotNull(authenticate(legacy));
    }

    @Test
    void 토큰이_없거나_위조되면_인증되지_않는다() throws Exception {
        assertNull(authenticate(null));
        assertNull(authenticate("not-a-token"));
    }
}
