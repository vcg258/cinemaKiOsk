package com.example.cinemakiosk.filter;

import com.example.cinemakiosk.util.LoginAttemptLimiter;
import com.google.gson.Gson;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.log4j.Log4j2;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AbstractAuthenticationProcessingFilter;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.Map;

@Log4j2
public class ApiLoginFilter extends AbstractAuthenticationProcessingFilter {
    private final LoginAttemptLimiter loginAttemptLimiter;

    public ApiLoginFilter(String defaultFilterProcessesUrl, LoginAttemptLimiter loginAttemptLimiter) {
        super(defaultFilterProcessesUrl);
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    /**
     * API 로그인을 위한 필터
     * @param request 요청 값
     * @param response 응답 값
     * @return 시큐리티 매니저에게 줄 로그인을 시도한 API JSON 데이터
     * @throws AuthenticationException 인증 예외
     * @throws IOException 값 예외
     * @throws ServletException 예외
     */
    @Override
    public Authentication attemptAuthentication(HttpServletRequest request, HttpServletResponse response) throws AuthenticationException, IOException, ServletException {
        log.info("Login attemptAuthentication()...");

        // GET방식 접근 X
        if (request.getMethod().equalsIgnoreCase("GET")) {
            log.info("GET 방식 접근 불가");
            return null;
        }

        Map<String, Object> jsonData = parseRequestJSON(request);

        // autoLogin request 속성에 저장 -> 성공 핸들러에서 가져온값
        String autoLogin = String.valueOf(jsonData.get("autoLogin"));
        request.setAttribute("autoLogin", autoLogin);
        log.info("autoLogin = {}", autoLogin);

        // 미인증 토큰 생성
        UsernamePasswordAuthenticationToken authenticationToken
                = new UsernamePasswordAuthenticationToken(
                jsonData.get("loginId"),
                jsonData.get("password"));
        // 인증 매니저 한테 검증을 의뢰
        String loginId = String.valueOf(jsonData.get("loginId"));
        if (loginAttemptLimiter.isLocked(loginId)) {
            throw new LockedException("로그인을 여러 번 실패해 잠시 막혔습니다.");
        }
        try {
            Authentication authentication = getAuthenticationManager().authenticate(authenticationToken);
            loginAttemptLimiter.recordSuccess(loginId);
            return authentication;
        } catch (AuthenticationException e) {
            loginAttemptLimiter.recordFailure(loginId);
            throw e;
        }
    }

    /**
     * Gson라이브러리 이용한 JSON -> Java(Map) 변환 메서드
     * @param request 요청값
     * @return Map
     */
    private Map<String, Object> parseRequestJSON(HttpServletRequest request) {
        try (Reader reader = new InputStreamReader(request.getInputStream())) {
            Gson gson = new Gson();
            return gson.fromJson(reader, Map.class);
        } catch (Exception e) {
            log.error(e.getMessage());
        }
        return null;
    }
}
