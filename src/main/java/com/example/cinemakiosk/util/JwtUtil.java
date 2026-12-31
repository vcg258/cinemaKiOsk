package com.example.cinemakiosk.util;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

@Log4j2
@Component
public class JwtUtil {

    @Value("${jwt.cinema.secret.key}")
    private String key;

    /**
     * 서명키 변환 (내부에서만 사용하도록 분리함)
     * @return 스크릿키 서명키로 변환한 값
     */
    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(key.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 토큰 생성 메서드
     * @param valueMap PayLoad 사용자의 데이터가 들어감
     * @param minutes 만료일
     * @return AccessToken, RefreshToken
     */
    public String generateToken(Map<String, Object> valueMap, int minutes) {

        return Jwts.builder()
                .header()
                    .type("JWT")
                    .and()
                .claims(valueMap)
                .issuedAt(Date.from(ZonedDateTime.now().toInstant())) // 세계 표준 시간으로 지정함 한국 시간 -9시간
                .expiration(Date.from(ZonedDateTime.now().plusMinutes(minutes).toInstant()))
                .signWith(getSigningKey()) // "alg", "HS256"를 자동으로 넣어주기때문에 수동으로 안넣음
                .compact(); // 위 모든 설정 합치고 JWT 문자열로 만듬
    }

    /**
     * AccessToken 생성. RefreshToken과 구분하기 위해 종류(type)를 함께 담는다.
     * RefreshToken은 DB 값과 비교해 검증하고 컬럼 길이(255자)가 정해져 있어 종류를 담지 않는다.
     */
    public String generateAccessToken(Map<String, Object> valueMap, int minutes) {
        Map<String, Object> claims = new HashMap<>(valueMap);
        claims.put("type", "access");
        return generateToken(claims, minutes);
    }

    /**
     * AccessToken 검증. 서명이 맞아도 AccessToken이 아니면 InvalidClaimException 발생
     */
    public Map<String, Object> validateAccessToken(String token) throws JwtException {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .require("type", "access")
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 토큰 검증
     * @param token 토큰
     * @return AccessToken, RefreshToken
     * @throws JwtException 검증 실패
     */
    public Map<String, Object> validateToken(String token) throws JwtException {
        return Jwts.parser()
                .verifyWith(getSigningKey()) // 서명키 검증
                .build()
                .parseSignedClaims(token) // PayLoad 데이터 검증 (위조된건지 만료인지)
                .getPayload(); // 위 조건 통과? 데이터 사용
    }

}