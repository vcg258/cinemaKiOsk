package com.example.cinemakiosk.service;

import com.example.cinemakiosk.domain.DiscountPolicyEntity;
import com.example.cinemakiosk.domain.enums.ConditionType;
import com.example.cinemakiosk.domain.enums.DiscountType;
import com.example.cinemakiosk.dto.DiscountPolicyDTO;
import com.example.cinemakiosk.dto.ScheduleDTO;
import com.example.cinemakiosk.repository.DiscountPolicyRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 결제 금액을 DB의 가격과 할인 정책으로 계산한다.
 * 요청에 담긴 금액은 사용자가 바꿀 수 있으므로 사용하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class PaymentAmountService {
    // 프론트 인원 타입 -> 할인 정책 이름 (프론트 discountApi.ts의 POLICY_MAPPING과 같아야 함)
    private static final Map<String, String> AGE_POLICY_NAMES = Map.of("teen", "청소년 할인", "senior", "경로 할인");

    private final CustomerService customerService;
    private final ScheduleService scheduleService;
    private final DiscountPolicyRepository discountPolicyRepository;

    /**
     * 좌석 가격 - 연령 할인 - 조조 할인 - 쿠폰 - 포인트
     * @param requestData 결제 요청 (scheduleId, seats, persons, couponNum, phone, usePoint)
     * @return 실제로 결제해야 하는 금액
     */
    public long calculate(JsonNode requestData) {
        JsonNode persons = requestData.path("persons");
        int seatCount = validateSeatCount(requestData.path("seats"), persons);

        ScheduleDTO schedule = scheduleService.getScheduleDTO(requestData.path("scheduleId").path("scheduleId").asLong());
        long seatCost = customerService.readSeat(customerService.getTheater(schedule.getNo()).getPolicyId()).getCost();
        List<DiscountPolicyEntity> policies = discountPolicyRepository
                .findAllByEndAtAfter(LocalDate.now().atStartOfDay()).stream()
                .filter(DiscountPolicyEntity::isActivation)
                .filter(policy -> policy.getDiscountType() == DiscountType.WON) // 인원 할인은 정액만 지원
                .toList();

        long total = seatCost * seatCount
                - ageDiscount(persons, policies)
                - earlyBirdDiscount(schedule, policies) * seatCount;
        total = Math.max(total, 0);
        total = Math.max(total - couponDiscount(requestData.path("couponNum").asText(""), total), 0);
        return total - usedPoint(requestData, total);
    }

    private int validateSeatCount(JsonNode seats, JsonNode persons) {
        Set<String> seatNumbers = new HashSet<>();
        seats.forEach(seat -> seatNumbers.add(seat.asText()));

        int personCount = 0;
        for (JsonNode count : persons) {
            if (count.asInt() < 0) {
                throw new IllegalArgumentException("인원 정보가 올바르지 않아 결제를 진행하지 않았습니다.");
            }
            personCount += count.asInt();
        }
        if (seats.isEmpty() || seatNumbers.size() != seats.size() || personCount != seats.size()) {
            throw new IllegalArgumentException("좌석 수와 인원수가 맞지 않아 결제를 진행하지 않았습니다.");
        }
        return seats.size();
    }

    private long ageDiscount(JsonNode persons, List<DiscountPolicyEntity> policies) {
        return persons.properties().stream()
                .mapToLong(person -> {
                    String policyName = AGE_POLICY_NAMES.getOrDefault(person.getKey(), person.getKey());
                    long discount = policies.stream()
                            .filter(policy -> policy.getConditionType() == ConditionType.AGE)
                            .filter(policy -> policy.getPolicyName().equals(policyName))
                            .mapToLong(DiscountPolicyEntity::getDiscountValue)
                            .findFirst().orElse(0);
                    return discount * person.getValue().asInt();
                })
                .sum();
    }

    // 조조: 06시 이상 10시 미만 시작 (프론트 isEarlyBirdTime과 같아야 함)
    private long earlyBirdDiscount(ScheduleDTO schedule, List<DiscountPolicyEntity> policies) {
        int hour = schedule.getStartAt().getHour();
        if (hour < 6 || hour >= 10) {
            return 0;
        }
        return policies.stream()
                .filter(policy -> policy.getConditionType() == ConditionType.TIME)
                .mapToLong(DiscountPolicyEntity::getDiscountValue)
                .findFirst().orElse(0);
    }

    private long couponDiscount(String couponNum, long total) {
        if (couponNum.isEmpty()) {
            return 0;
        }
        DiscountPolicyDTO policy = customerService.authCoupon(couponNum).getDiscountPolicy(); // 사용됨/만료 쿠폰은 예외 발생
        return policy.getDiscountType() == DiscountType.WON
                ? policy.getDiscountValue()
                : total * policy.getDiscountValue() / 100;
    }

    private long usedPoint(JsonNode requestData, long total) {
        long usePoint = requestData.path("usePoint").asLong();
        if (usePoint == 0) {
            return 0;
        }
        String phone = requestData.path("phone").asText("");
        if (usePoint < 0 || usePoint > total || phone.isEmpty()
                || usePoint > customerService.getMember(phone).getPoint()) {
            throw new IllegalArgumentException("사용할 수 없는 포인트라 결제를 진행하지 않았습니다.");
        }
        return usePoint;
    }
}
