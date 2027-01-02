package com.example.cinemakiosk.util;

import io.jsonwebtoken.InvalidClaimException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtUtilTest {
    @Test
    @DisplayName("RefreshToken은 AccessToken으로 쓸 수 없다")
    void rejectsWrongTokenType() {
        JwtUtil jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "key", "unit-test-only-key-0123456789-0123456789");
        String refreshToken = jwtUtil.generateToken(Map.of("loginId", "staff"), 1);

        assertThat(jwtUtil.validateAccessToken(jwtUtil.generateAccessToken(Map.of("loginId", "staff"), 1)))
                .containsEntry("loginId", "staff");
        assertThatThrownBy(() -> jwtUtil.validateAccessToken(refreshToken))
                .isInstanceOf(InvalidClaimException.class);
    }
}
