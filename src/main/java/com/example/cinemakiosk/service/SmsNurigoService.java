package com.example.cinemakiosk.service;

import com.example.cinemakiosk.domain.enums.AuthResult;

public interface SmsNurigoService {
    // 내용을 정해서 문자를 발송하는 메서드
    void sendSms(String toPhone, String content);

    // 인증번호 발송
    void AuthenticationNumber(String toPhone);

    // 인증번호 검증
    AuthResult comparison(String toPhone, String inputCode);

    // 인증에 성공한 번호에 인증 토큰 발급
    String issueVerificationToken(String phone);

    // 결제할 때 받은 토큰이 해당 번호로 인증한 토큰인지 확인
    boolean isVerified(String phone, String token);

    // 영수증
    void receipt (String toPhone, String uuid);
}
