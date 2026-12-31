package com.example.cinemakiosk.service;

import com.example.cinemakiosk.domain.DiscountPolicyEntity;
import com.example.cinemakiosk.domain.enums.ConditionType;
import com.example.cinemakiosk.domain.enums.DiscountType;
import com.example.cinemakiosk.dto.*;
import com.example.cinemakiosk.repository.DiscountPolicyRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentAmountServiceTest {
    private final CustomerService customerService = mock(CustomerService.class);
    private final ScheduleService scheduleService = mock(ScheduleService.class);
    private final DiscountPolicyRepository discountPolicyRepository = mock(DiscountPolicyRepository.class);
    private final PaymentAmountService service =
            new PaymentAmountService(customerService, scheduleService, discountPolicyRepository);

    @BeforeEach
    void setUp() {
        when(scheduleService.getScheduleDTO(1L)).thenReturn(schedule(14));
        when(scheduleService.getScheduleDTO(2L)).thenReturn(schedule(9));
        when(customerService.getTheater(1L)).thenReturn(TheaterDTO.builder().no(1L).policyId(1L).build());
        when(customerService.readSeat(1L)).thenReturn(SeatPolicyDTO.builder().policyId(1L).cost(10_000L).build());
        when(customerService.getMember("01011112222"))
                .thenReturn(MemberDTO.builder().phone("01011112222").point(3_000).build());
        when(discountPolicyRepository.findAllByEndAtAfter(any())).thenReturn(List.of(
                policy("청소년 할인", ConditionType.AGE, 2_000, true),
                policy("경로 할인", ConditionType.AGE, 3_000, false),
                policy("조조 할인", ConditionType.TIME, 1_000, true)));
    }

    @Test
    @DisplayName("요청의 amount와 상관없이 좌석 가격과 인원 할인으로 금액을 계산한다")
    void calculatesFromSeatPriceAndAgeDiscount() {
        assertThat(calculate("""
                {"amount":1,"scheduleId":{"scheduleId":1},"seats":["A1","A2"],"persons":{"adult":1,"teen":1}}"""))
                .isEqualTo(18_000);
    }

    @Test
    @DisplayName("비활성화된 할인 정책은 적용하지 않는다")
    void ignoresInactivePolicy() {
        assertThat(calculate("""
                {"scheduleId":{"scheduleId":1},"seats":["A1"],"persons":{"senior":1}}"""))
                .isEqualTo(10_000);
    }

    @Test
    @DisplayName("06시 이상 10시 미만 상영은 인원마다 조조 할인을 적용한다")
    void appliesEarlyBirdDiscount() {
        assertThat(calculate("""
                {"scheduleId":{"scheduleId":2},"seats":["A1","A2"],"persons":{"adult":2}}"""))
                .isEqualTo(18_000);
    }

    @Test
    @DisplayName("쿠폰 비율 할인을 적용한 뒤 포인트를 뺀다")
    void appliesCouponThenPoint() {
        when(customerService.authCoupon("coupon")).thenReturn(CouponDTO.builder().discountPolicy(
                DiscountPolicyDTO.builder().discountType(DiscountType.RATIO).discountValue(15L).build()).build());

        assertThat(calculate("""
                {"scheduleId":{"scheduleId":1},"seats":["A1"],"persons":{"adult":1},
                 "couponNum":"coupon","phone":"01011112222","usePoint":3000}"""))
                .isEqualTo(5_500);
    }

    @Test
    @DisplayName("인원수와 좌석 수가 다르거나 인원수가 음수면 거절한다")
    void rejectsInvalidPersons() {
        rejects("""
                {"scheduleId":{"scheduleId":1},"seats":["A1","A2"],"persons":{"adult":1}}""");
        rejects("""
                {"scheduleId":{"scheduleId":1},"seats":["A1"],"persons":{"adult":-1,"teen":2}}""");
        rejects("""
                {"scheduleId":{"scheduleId":1},"seats":["A1"]}""");
        rejects("""
                {"scheduleId":{"scheduleId":1},"seats":["A1","A1"],"persons":{"adult":2}}""");
    }

    @Test
    @DisplayName("보유량을 넘거나 음수이거나 회원이 아닌 포인트 사용은 거절한다")
    void rejectsInvalidPoint() {
        String request = """
                {"scheduleId":{"scheduleId":1},"seats":["A1"],"persons":{"adult":1},"phone":"%s","usePoint":%d}""";
        rejects(request.formatted("01011112222", 3_001));
        rejects(request.formatted("01011112222", -1));
        rejects(request.formatted("", 1_000));
    }

    private long calculate(String json) {
        try {
            JsonNode request = new ObjectMapper().readTree(json);
            return service.calculate(request);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new AssertionError(e);
        }
    }

    private void rejects(String json) {
        assertThatIllegalArgumentException().isThrownBy(() -> calculate(json));
    }

    private static ScheduleDTO schedule(int hour) {
        return ScheduleDTO.builder().no(1L).startAt(LocalDateTime.of(2027, 1, 1, hour, 0)).build();
    }

    private static DiscountPolicyEntity policy(String name, ConditionType type, long value, boolean activation) {
        return DiscountPolicyEntity.builder().policyName(name).conditionType(type)
                .discountType(DiscountType.WON).discountValue(value).activation(activation).build();
    }
}
