package com.example.cinemakiosk.service;

import com.example.cinemakiosk.domain.PaymentDetailsEntity;
import com.example.cinemakiosk.domain.enums.AuthResult;
import com.example.cinemakiosk.repository.PaymentDetailsRepository;
import com.example.cinemakiosk.mapper.ReservationDetailsMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** 실제 문자를 보내지 않고 발송 제한과 인증 횟수 제한만 확인한다. */
class SmsLimitTest {
    private final PaymentDetailsRepository paymentRepository = mock(PaymentDetailsRepository.class);
    private final SmsNurigoServiceImpl service =
            spy(new SmsNurigoServiceImpl(mock(ReservationDetailsMapper.class), paymentRepository));

    @Test
    @DisplayName("인증번호를 5번 틀리면 맞는 번호도 더는 통하지 않는다")
    void blocksGuessing() {
        String code = requestCode("01000000001");
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 5; i++) {
            assertThat(service.comparison("01000000001", wrong)).isEqualTo(AuthResult.MISMATCH);
        }
        assertThat(service.comparison("01000000001", code)).isEqualTo(AuthResult.None);
    }

    @Test
    @DisplayName("인증번호는 1분에 한 번만 보낸다")
    void limitsResend() {
        String code = requestCode("01000000002");
        assertThatIllegalStateException().isThrownBy(() -> service.AuthenticationNumber("01000000002"));
        assertThat(service.comparison("01000000002", code)).isEqualTo(AuthResult.SUCCESS);
    }

    @Test
    @DisplayName("인증 토큰은 인증한 번호에만 통한다")
    void tokenIsBoundToPhone() {
        String token = service.issueVerificationToken("01000000003");
        assertThat(service.isVerified("01000000003", token)).isTrue();
        assertThat(service.isVerified("01000000004", token)).isFalse();
        assertThat(service.isVerified("01000000003", "")).isFalse();
    }

    @Test
    @DisplayName("번호별 하루 10건, 전체 하루 100건을 넘으면 보내지 않는다")
    void limitsDailyCount() {
        for (int i = 0; i < 10; i++) count("01000000005");
        assertThatIllegalStateException().isThrownBy(() -> count("01000000005"));
        for (int i = 0; i < 90; i++) count("010100000" + (10 + i));
        assertThatIllegalStateException().isThrownBy(() -> count("01000000006"));
    }

    @Test
    @DisplayName("휴대폰 번호가 아니면 보내지 않는다")
    void rejectsInvalidPhone() {
        assertThatIllegalArgumentException().isThrownBy(() -> count("0212345678"));
        assertThatIllegalArgumentException().isThrownBy(() -> count(""));
    }

    @Test
    @DisplayName("결제하고 30분이 지나면 영수증 문자를 보내지 않는다")
    void rejectsOldReceipt() {
        when(paymentRepository.findById("old")).thenReturn(Optional.of(
                PaymentDetailsEntity.builder().createAt(LocalDateTime.now().minusMinutes(31)).build()));
        assertThatIllegalStateException().isThrownBy(() -> service.receipt("01000000007", "old"))
                .withMessageContaining("30분");
        verify(service, never()).sendSms(any(), any());
    }

    private String requestCode(String phone) {
        doNothing().when(service).sendSms(any(), any());
        service.AuthenticationNumber(phone);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(service).sendSms(eq(phone), content.capture());
        return content.getValue().replaceAll("\\D", "");
    }

    private void count(String phone) {
        ReflectionTestUtils.invokeMethod(service, "countSending", phone);
    }
}
