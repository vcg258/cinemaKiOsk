package com.example.cinemakiosk.controller;

import com.example.cinemakiosk.dto.MemberDTO;
import com.example.cinemakiosk.service.CustomerService;
import com.example.cinemakiosk.service.SmsNurigoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 조회와 가입이 인증한 번호에만 허용되는지 확인한다. */
class CustomerMemberVerificationTest {
    private static final String URL = "/api/member/01000000001";

    private final CustomerService customerService = mock(CustomerService.class);
    private final SmsNurigoService smsNurigoService = mock(SmsNurigoService.class);
    private final MockMvc mockMvc =
            MockMvcBuilders.standaloneSetup(new CustomerController(customerService, smsNurigoService)).build();

    @BeforeEach
    void setUp() {
        when(smsNurigoService.isVerified("01000000001", "valid")).thenReturn(true);
        when(customerService.getMember("01000000001"))
                .thenReturn(MemberDTO.builder().phone("01000000001").point(500).build());
    }

    @Test
    @DisplayName("토큰이 없거나 틀리면 회원을 조회하거나 만들지 않는다")
    void rejectsUnverified() {
        assertThatThrownBy(() -> mockMvc.perform(get(URL))).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mockMvc.perform(post(URL).header("X-Verification-Token", "wrong")))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(customerService);
    }

    @Test
    @DisplayName("인증한 번호는 조회하고 가입할 수 있다")
    void allowsVerified() throws Exception {
        mockMvc.perform(get(URL).header("X-Verification-Token", "valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.point").value(500));
        mockMvc.perform(post(URL).header("X-Verification-Token", "valid")).andExpect(status().isOk());
        verify(customerService).createMember(any());
    }
}
