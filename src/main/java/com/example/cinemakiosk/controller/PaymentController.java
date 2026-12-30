package com.example.cinemakiosk.controller;

import com.example.cinemakiosk.dto.*;
import com.example.cinemakiosk.dto.requestDTO.AdminReservationRequest;
import com.example.cinemakiosk.service.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.io.*;
import java.util.*;

@Log4j2
@RestController // @Controller + @ResponseBody 합쳐진 것
@RequiredArgsConstructor
@RequestMapping(value = "/api")
public class PaymentController {

    private final ObjectMapper objectMapper; // 스프링이 자동으로 주입해주는 JSON 변환기
    private final PaymentDetailsService paymentDetailsService; //결제 내역 등록을 위해서 작성.
    private final RefundService refundService;

    @Value("${toss.secret-key}")
    private String tossSecretKey; // 토스 시크릿 키 (환경변수 TOSS_SECRET_KEY)

    /**
     * 결제를 확정짓는 메서드
     * @param jsonBody 결제 요청 JSON 본문 (payType, orderId, amount, paymentKey 포함)
     * @return 결제 처리 결과 ResponseEntity (성공 시 200, 실패 시 400)
     * @throws Exception 외부 토스 결제 API 호출 실패 시
     */
    @PostMapping(value = "/payment/confirm")
    public ResponseEntity<JsonNode> confirmPayment(@RequestBody String jsonBody) throws Exception {
        log.info("결제 컨펌 로직 시작");
        log.info("jsonBody : {}", jsonBody);


        // 1. 파싱 (Jackson 사용)
        JsonNode requestData = objectMapper.readTree(jsonBody);
        String payType = requestData.path("payType").asText(); // 기본값 CARD
        String orderId = requestData.path("orderId").asText();
        String amountStr = requestData.path("amount").asText("0");
        long amount = Long.parseLong(amountStr);

        String PAY_TYPE_CARD = "CARD";

        // 할인후 금액이 0보다 클경우만 토스 승인 (전액 포인트할인이 적용될 경우를 생각함)
        boolean cardPayment = PAY_TYPE_CARD.equalsIgnoreCase(payType) && amount > 0;

        // 2. 좌석 중복 확인 -> 토스 승인 -> DB 저장
        JsonNode responseResult = paymentDetailsService.confirmAndSave(requestData, orderId, amount, cardPayment);

        // 토스 승인이 완료되지 않았으면 실패 처리
        if (!"DONE".equals(responseResult.path("status").asText())) {
            return ResponseEntity.status(400).body(responseResult);
        }
        return ResponseEntity.ok(responseResult);
    }

    /**
     * 결제 내역 단일 조회
     * @param no 조회할 결제 내역 UUID
     * @return 조회된 결제 내역 DTO
     */
    @GetMapping("/admin/payment/read/{uuid}")
    public ResponseEntity<PaymentDetailsDTO> readOne(@PathVariable("uuid") String no) {
        log.info("찾으려는 uuid : {}", no);
        PaymentDetailsDTO paymentDetailsDTO = paymentDetailsService.read(no);
        log.info("조회된 결제 내역 : {}", paymentDetailsDTO);
        return ResponseEntity.ok(paymentDetailsDTO);
    }

    @PostMapping("/admin/payment/refund")
    public ResponseEntity<Void> refund(@RequestBody String jsonBody) throws JsonProcessingException {
        //1. payment값이 필요함
        //2. 결제 내역 정보가 필요함
        log.info("jsonBody : {}", jsonBody);


        log.error("경계");
        // 1. 파싱 (Jackson 사용)
        JsonNode requestData = objectMapper.readTree(jsonBody);
        String paymentKey = requestData.get("paymentKey").asText();
        String paymentId = requestData.get("paymentId").asText();

        if (paymentKey == null || paymentKey.isBlank() || paymentKey.equals("point") || paymentKey.equals("admin")) {
            log.info("환불할 금액 0원 이거나 관리자 예매(현장 결제를 가정함) 이므로 토스 호출 하지않음: {}", paymentId);
            refundService.refund(paymentId);
            return ResponseEntity.ok().build();
        }


        RestTemplate restTemplate = new RestTemplate();

        //환불처리
        // 1. URL 설정
        String url = "https://api.tosspayments.com/v1/payments/" + paymentKey + "/cancel";

        // 2. 헤더 설정 (Authorization & Content-Type)
        HttpHeaders headers = new HttpHeaders();
        // Authorization: Basic {Base64 인코딩된 시크릿키}

        String encodedKey = Base64.getEncoder().encodeToString((tossSecretKey + ":").getBytes()); // 2. 키 뒤에 콜론(:)을 더하고 Base64로 변환

        headers.set("Authorization", "Basic " + encodedKey);
        headers.setContentType(MediaType.APPLICATION_JSON);

        // 3. 바디(데이터) 설정
        Map<String, String> map = new HashMap<>();
        map.put("cancelReason", "구매자가 취소를 원함");

        HttpEntity<Map<String, String>> entity = new HttpEntity<>(map, headers);

        // 4. API 호출 및 응답 받기
        try {
            ResponseEntity<String> response = restTemplate.postForEntity(url, entity, String.class);
            log.info("{} : {}", response.getStatusCode(), response.getBody());

            if (response.getStatusCode() == HttpStatus.OK) {
                System.out.println("취소 성공: " + response.getBody());

                //환불처리
                refundService.refund(paymentId);

            }
        } catch (Exception e) {
            System.err.println("취소 실패: " + e.getMessage());
        }

        return ResponseEntity.ok().build();
    }

    @Operation(summary = "결제 내역 모두 조회 (페이징)")
    @GetMapping("/admin/payment/list")
    public ResponseEntity<Page<PaymentDetailsDTO>> readAllPayment(@RequestParam(defaultValue = "1") int page) {
        return ResponseEntity.ok(paymentDetailsService.readAll(page));
    }

    @Operation(summary = "관리자 직접 예매")
    @PostMapping("/admin/payment/admin-reserve")
    public ResponseEntity<Void> adminReserve(@RequestBody AdminReservationRequest request) {
        paymentDetailsService.saveAdminReservation(request);
        return ResponseEntity.ok().build();
    }

}