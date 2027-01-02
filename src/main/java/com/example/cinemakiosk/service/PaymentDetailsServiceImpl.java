package com.example.cinemakiosk.service;

import com.example.cinemakiosk.domain.PaymentDetailsEntity;
import com.example.cinemakiosk.domain.enums.Status;
import com.example.cinemakiosk.domain.enums.Type;
import com.example.cinemakiosk.dto.*;
import com.example.cinemakiosk.dto.requestDTO.AdminReservationRequest;
import com.example.cinemakiosk.mapper.PaymentDetailsMapper;
import com.example.cinemakiosk.repository.PaymentDetailsRepository;
import com.example.cinemakiosk.vo.PaymentDetailsVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.*;

@Log4j2
@Service
@RequiredArgsConstructor
public class PaymentDetailsServiceImpl implements PaymentDetailsService {

    private final PaymentDetailsMapper paymentDetailsMapper;
    private final PaymentDetailsRepository paymentDetailsRepository;
    private final ReservationService reservationService; //확정된 예매 등록을 위해서 작성
    private final MemberService memberService; //포인트 관리를 위해서 작성.
    private final ScheduleService scheduleService; // 스케쥴 정보를 그냥 받아오는게 빠를듯.
    private final DiscountPolicyService discountPolicyService;
    private final PaymentAmountService paymentAmountService; // 결제 금액 계산
    private final SmsNurigoService smsNurigoService; // 전화번호 인증 확인
    private final ObjectMapper objectMapper; // 스프링이 자동으로 주입해주는 JSON 변환기
    private final CustomerService customerService; // 결제 처리 중 고객 조회는 권한 검증이 없는 고객 전용 서비스 사용

    @Value("${toss.secret-key}")
    private String tossSecretKey; // 토스 시크릿 키 (환경변수 TOSS_SECRET_KEY)


    //결제 시도 및 결과 등록
    @Override
    public void create(PaymentDetailsDTO paymentDetailsDTO) {
        paymentDetailsRepository.save(PaymentDetailsDTO.toEntity(paymentDetailsDTO));
    }


    //결제 내역 조회
    @Override
    public PaymentDetailsDTO read(String uuid) {
        // 결제내역 상세조회는 프론트에서 모든 로그인 관리자에게 열려있는 기능 + RefundService 내부에서도 재사용되므로 권한 검증 없음
        PaymentDetailsVO paymentDetailsVO = paymentDetailsMapper.selectOneById(uuid);
        return PaymentDetailsVO.toDTO(paymentDetailsVO);
    }


    //결제 내역 전체조회
    @Override
    public Page<PaymentDetailsDTO> readAll(int page) {
        // 결제내역 전체조회는 프론트에서 모든 로그인 관리자에게 열려있는 기능이라 권한 검증 없음
        int offset = (page - 1) * 10;
        long count = paymentDetailsRepository.count();
        List<PaymentDetailsVO> paymentDetailsVOS = paymentDetailsMapper.selectAll(offset);
        Pageable pageable = PageRequest.of(page - 1, 10, Sort.by("createAt").descending());
        log.info("{}번 ~ {}번", offset + 1, offset + 10);
        return new PageImpl<>(paymentDetailsVOS.stream().map(PaymentDetailsVO::toDTO).toList(), pageable, count);
    }

    //결제 내역 변경
    @Override
    @Transactional
    public void updateToReturn(PaymentDetailsDTO paymentDetailsDTO) {
        PaymentDetailsEntity entity = paymentDetailsRepository.findById(paymentDetailsDTO.getId()).orElseThrow();
        entity.changeStatus(Status.RETURN);
        entity.getReservationDetailsEntity().changeReturned(true);
        paymentDetailsRepository.save(entity);
    }

    /**
     * 좌석 중복 확인 -> 전화번호 인증, 금액 검증 -> 토스 승인 -> DB 저장
     * 같은 스케줄의 결제는 락으로 한 건씩 처리되므로, 늦은 쪽은 토스 승인 전에 중단되어 돈이 빠져나가지 않는다.
     * @return 토스 응답 (status가 DONE이 아니면 승인 실패이며 DB에 저장하지 않음)
     */
    @Override
    @Transactional
    public JsonNode confirmAndSave(JsonNode requestData, String orderId, long amount) {
        Long scheduleId = requestData.path("scheduleId").path("scheduleId").asLong();
        List<String> seats = new ArrayList<>();
        requestData.path("seats").forEach(seat -> seats.add(seat.asText()));
        reservationService.lockAndCheckSeats(scheduleId, seats);

        // 다른 회원의 번호로 포인트를 쓰지 못하도록, 인증한 번호인지 확인 (비회원은 번호 없음)
        String phone = requestData.path("phone").asText("");
        if (!phone.isEmpty() && !smsNurigoService.isVerified(phone, requestData.path("verificationToken").asText(""))) {
            throw new IllegalArgumentException("전화번호 인증이 확인되지 않아 결제를 진행하지 않았습니다.");
        }

        if (amount != paymentAmountService.calculate(requestData)) {
            throw new IllegalArgumentException("결제 금액이 올바르지 않아 결제를 진행하지 않았습니다.");
        }

        JsonNode result;
        if (amount > 0) { // 쿠폰/포인트로 전액 할인된 경우만 토스 승인을 생략
            result = confirmTossPayment(orderId, amount, requestData.get("paymentKey").asText());
            if (!"DONE".equals(result.path("status").asText())) { // 본문이 빈 오류 응답도 실패로 처리
                return result;
            }
        } else {
            log.info("포인트 전액 결제 처리: {}", orderId);
            ObjectNode successNode = objectMapper.createObjectNode();
            successNode.put("status", "DONE");
            successNode.put("orderId", orderId);
            successNode.put("method", "POINT");
            result = successNode;
        }

        savePaymentInfo(requestData, amount);
        return result;
    }

    /**
     * DB 저장 공통 로직 (Reservation, Payment, Point History)
     */
    @Transactional
    public void savePaymentInfo(JsonNode requestData, long amount) {
        log.info("데이터 저장 로직 시작.");
        String orderId = requestData.get("orderId").asText();
        String paymentKey = requestData.get("paymentKey").asText();
        String phone = requestData.get("phone").asText(null); // 없으면 비회원 null 반환
        boolean isGuest = phone == null || phone.isEmpty();

        long usePoint = requestData.get("usePoint").asLong();
        Long scheduleIdValue = requestData.path("scheduleId").path("scheduleId").asLong();
        log.error("경계1");
        // 좌석 정보 파싱
        List<ReservationSeatDTO> seats = new ArrayList<>();

        JsonNode seatsNode = requestData.get("seats");
        if (seatsNode != null && seatsNode.isArray()) {
            for (JsonNode seat : seatsNode) {
                seats.add(ReservationSeatDTO.builder().seatNumber(seat.asText()).build());
            }
        }
        log.error("경계2 {}", seats);
        ScheduleDTO schedule = scheduleService.getScheduleDTO(scheduleIdValue);
        String couponStr = requestData.path("couponNum").asText("");
        CouponDTO couponNum = couponStr.isEmpty() ? null : customerService.getCoupon(couponStr); // 고객 결제 흐름 - 권한검증 없는 내부 조회로 교체
        log.error("경계3");
        MemberDTO member = null;
        BonusPolicyDTO bonusPolicy = null;

        if (!isGuest) {
            member = customerService.getMember(phone); // 고객 결제 흐름 - 권한검증 없는 고객 전용 조회로 교체
            bonusPolicy = customerService.getBonusPolicy(member.getGrade()); // 고객 결제 흐름 - 권한검증 없는 내부 조회로 교체
        }

        // 1. 예매 등록
        ReservationDetailsDTO reservation = ReservationDetailsDTO.builder()
                .id(orderId)
                .schedule(schedule)
                .phone(isGuest ? null : member) // 비회원 null
                .seats(seats)
                .returned(false)
                .createAt(LocalDateTime.now())
                .build();

        log.error("경계4");
        ReservationDetailsDTO reservationDetailsDTO = reservationService.create(reservation);
        log.error("경계5");
        // 2. 결제 상세 등록
        PaymentDetailsDTO payment = PaymentDetailsDTO.builder()
                .id(orderId)
                .reservation(reservationDetailsDTO)
                .bonusPolicy(isGuest ? null : bonusPolicy) // 비회원 null
                .couponNum(couponNum)
                .cost(amount)
                .createAt(LocalDateTime.now())
                .usePoint(isGuest ? 0L : usePoint) // 비회원 포인트 사용 X
                .status(Status.PAY)
                .paymentKey(paymentKey)
                .build();
        log.error("경계7");
        create(payment);
        log.error("경계8");

        // 쿠폰을 사용할 경우 사용여부 변경
        if (couponNum != null) {
            CouponDTO dto = CouponDTO.builder()
                    .couponNum(couponNum.getCouponNum())
                    .status(false)
                    .build();
            discountPolicyService.updateStatus(dto);
            log.info("지정 쿠폰 : {}", dto);
        }

        // 3. 포인트 처리
        if (!isGuest) {
            int earnPoint = (int) (amount * bonusPolicy.getGiveValue() / 100);

            log.error("경계9");
            // 사용 내역 - 통과
            if (usePoint > 0) {
                memberService.pointHistoryCreate(PointHistoryDTO.builder()
                        .paymentId(orderId).phone(phone).type(Type.USE).amountPoint((int) usePoint)
                        .createAt(LocalDateTime.now()).title("영화 예매 포인트 사용")
                        .build());
                log.info("Point log");
            }

            log.error("경계10");
            // 적립 내역 - 걸림
            if (earnPoint > 0) {
                memberService.pointHistoryCreate(PointHistoryDTO.builder()
                        .paymentId(orderId).phone(phone).type(Type.EARN).amountPoint(earnPoint)
                        .createAt(LocalDateTime.now())
                        .build());
                log.info("Point Earn {}", earnPoint);

            }
            log.error("경계11");
            // 회원 등급 확인
            memberService.updateGrade(member.getPhone());
            // 멤버 실제 포인트 업데이트
            log.info("멤버 확인 : {}", member);
        }

        log.info("DB 저장 및 포인트 갱신 완료: 주문번호 {}", orderId);
    }

    /**
     * 관리자 직접 예매 로직 (토스 결제 없이 바로 DB 저장)
     */
    @Transactional
    @Override
    public void saveAdminReservation(AdminReservationRequest request) {
        // 관리자 직접예매는 프론트에서 모든 로그인 관리자에게 열려있는 기능이라 권한 검증 없음
        String orderId = java.util.UUID.randomUUID().toString();

        reservationService.lockAndCheckSeats(request.getScheduleId(), request.getSeats());

        ScheduleDTO schedule = scheduleService.getScheduleDTO(request.getScheduleId());

        List<ReservationSeatDTO> seats = request.getSeats().stream()
                .map(seatNum -> ReservationSeatDTO.builder().seatNumber(seatNum).build())
                .toList();

        // 1. 예매 등록
        ReservationDetailsDTO reservation = ReservationDetailsDTO.builder()
                .id(orderId)
                .schedule(schedule)
                .phone(null)
                .seats(seats)
                .returned(false)
                .createAt(LocalDateTime.now())
                .build();

        ReservationDetailsDTO savedReservation = reservationService.create(reservation);

        // 2. 좌석 정가 계산: schedule.no -> theater.policyId -> seatPolicy.cost × 좌석 수
        TheaterDTO theater = customerService.getTheater(schedule.getNo()); // 관리자 즉석예매 - 권한검증 없는 내부 조회로 교체 (ROLE_THEATER_LIST 없어도 가능해야 함)
        SeatPolicyDTO seatPolicy = customerService.readSeat(theater.getPolicyId());
        long cost = seatPolicy.getCost() * request.getSeats().size();

        // 3. 결제 내역 등록 (관리자 예매는 현장결제로 paymentKey="admin", 포인트/쿠폰 없음)
        PaymentDetailsDTO payment = PaymentDetailsDTO.builder()
                .id(orderId)
                .reservation(savedReservation)
                .bonusPolicy(null)
                .couponNum(null)
                .cost(cost)
                .createAt(LocalDateTime.now())
                .usePoint(0L)
                .status(Status.PAY)
                .paymentKey("admin")
                .build();

        create(payment);

        log.info("관리자 예매 완료: 주문번호 {}", orderId);
    }

    /**
     * 토스 API 승인 요청 메서드
     */
    public JsonNode confirmTossPayment(String orderId, long amount, String paymentKey) {
        String url = "https://api.tosspayments.com/v1/payments/confirm";

        // 1. 헤더 설정 (Basic Auth 및 Content-Type)
        HttpHeaders headers = new HttpHeaders();
        headers.setBasicAuth(tossSecretKey, ""); // 콜론(:) 처리를 자동으로 해줍니다.
        headers.setContentType(MediaType.APPLICATION_JSON);

        // 2. 바디 데이터 생성 (Map 또는 DTO 사용 가능)
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", orderId);
        payload.put("amount", amount);
        payload.put("paymentKey", paymentKey);

        // 3. 요청 객체(HttpEntity) 생성
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(payload, headers);

        // 응답을 기다리는 동안 스케줄 락을 잡고 있으므로 대기 시간을 제한함
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(5_000);
        requestFactory.setReadTimeout(30_000);
        RestTemplate restTemplate = new RestTemplate(requestFactory);

        try {
            // 4. POST 요청 및 응답 처리
            return restTemplate.postForObject(url, entity, JsonNode.class);
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            // 5. 에러 발생 시(400, 500 등) 에러 바디(JSON)를 파싱하여 반환
            log.warn("토스 결제 승인 실패 - orderId: {}, status: {}, body: {}", orderId, e.getStatusCode(), e.getResponseBodyAsString());
            try {
                return objectMapper.readTree(e.getResponseBodyAsString());
            } catch (Exception ex) {
                log.error("토스 에러 응답 파싱 실패", ex);
                return null;
            }
        }
    }
}
