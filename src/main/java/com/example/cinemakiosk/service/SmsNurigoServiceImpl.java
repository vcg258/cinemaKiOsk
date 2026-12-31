package com.example.cinemakiosk.service;

import com.example.cinemakiosk.domain.PaymentDetailsEntity;
import com.example.cinemakiosk.domain.enums.AuthResult;
import com.example.cinemakiosk.domain.enums.Rating;
import com.example.cinemakiosk.domain.enums.Status;
import com.example.cinemakiosk.dto.PaymentDetailsDTO;
import com.example.cinemakiosk.dto.ReservationDetailsDTO;
import com.example.cinemakiosk.mapper.ReservationDetailsMapper;
import com.example.cinemakiosk.repository.PaymentDetailsRepository;
import com.example.cinemakiosk.vo.ReservationDetailsVO;
import com.solapi.sdk.SolapiClient;
import com.solapi.sdk.message.exception.SolapiEmptyResponseException;
import com.solapi.sdk.message.exception.SolapiMessageNotReceivedException;
import com.solapi.sdk.message.exception.SolapiUnknownException;
import com.solapi.sdk.message.model.Message;
import com.solapi.sdk.message.service.DefaultMessageService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Log4j2
@Service
@RequiredArgsConstructor
public class SmsNurigoServiceImpl implements SmsNurigoService{


    private final ReservationDetailsMapper reservationDetailsMapper;
    private final PaymentDetailsRepository paymentDetailsRepository;

    @Value("${sms.api.key}")
    private String apiKey;
    @Value("${sms.api.secret}")
    private String apiSecret;
    @Value("${sms.api.phone}")
    private String fromPhone;

    // 인증번호 입력받는 Map
    private static final Map<String, String> authentication = new ConcurrentHashMap<>();
    // 인증번호 제한시간확인용 Map
    private static final Map<String, LocalDateTime> expiredAt = new ConcurrentHashMap<>();

    // 인증번호를 틀린 횟수
    private static final Map<String, Integer> failCounts = new ConcurrentHashMap<>();
    // 인증 토큰 -> 인증한 번호와 만료 시각
    private static final Map<String, VerifiedPhone> verifiedPhones = new ConcurrentHashMap<>();

    private static final int MAX_FAIL_COUNT = 5; // 인증번호를 틀릴 수 있는 횟수
    private static final int VERIFIED_MINUTES = 30; // 인증 토큰과 영수증 발송 유효시간
    private static final int PHONE_DAILY_LIMIT = 10; // 번호 하나가 하루에 받을 수 있는 문자 수
    private static final int TOTAL_DAILY_LIMIT = 100; // 하루에 보낼 수 있는 전체 문자 수 (문자 요금 제한)

    // 오늘 보낸 문자 수 (날짜가 바뀌면 초기화)
    private final Map<String, Integer> sentCounts = new HashMap<>();
    private LocalDate countDate = LocalDate.now();

    private DefaultMessageService messageService;

    private record VerifiedPhone(String phone, LocalDateTime expiredAt) {}

    // Value 주입후 생성하기 위해
    @PostConstruct
    public void init() {
        this.messageService = SolapiClient.INSTANCE.createInstance(apiKey, apiSecret);
    }

    /**
     * 폰 번호와 내용입력시 폰 번호에 내용 메시지 보냄
     * @param toPhone
     * @param content
     */
    public void sendSms(String toPhone, String content) {
        countSending(toPhone);

        messageService = SolapiClient.INSTANCE.createInstance(apiKey, apiSecret);
        Message message = new Message();
        message.setFrom(fromPhone);
        message.setTo(toPhone);
        message.setText(content);

        try {
            messageService.send(message); // 메시지 발송
        } catch (SolapiMessageNotReceivedException e) {
            // 발송에 실패한 메시지 목록을 확인할 수 있습니다
            log.error(e.getFailedMessageList());
            log.error(e.getMessage());
            throw new RuntimeException(e);
        } catch (SolapiEmptyResponseException e) {
            throw new RuntimeException(e);
        } catch (SolapiUnknownException e) {
            throw new RuntimeException(e);
        }

    }

    /**
     * 폰 번호 입력시 그 번호에 랜덤 6자리 숫자 발송
     * @param toPhone
     */
    public synchronized void AuthenticationNumber(String toPhone) {
        // 유효시간이 3분이므로, 2분 넘게 남았으면 보낸 지 1분이 안 된 것
        LocalDateTime expiry = expiredAt.get(toPhone);
        if (expiry != null && expiry.isAfter(LocalDateTime.now().plusMinutes(2))) {
            throw new IllegalStateException("인증번호는 1분에 한 번만 받을 수 있습니다. 잠시 후 다시 시도해 주세요.");
        }

        // 000,000 ~ 999,999 범위의 숫자 생성
        String randomNumber = String.format("%06d", new SecureRandom().nextInt(1_000_000));
        sendSms(toPhone, "인증번호 발송: " + randomNumber);

        authentication.put(toPhone, randomNumber);
        expiredAt.put(toPhone, LocalDateTime.now().plusMinutes(3)); // 제한시간 (3분)
        failCounts.remove(toPhone);
    }


    /**
     * 인증번호 검증
     * @param toPhone
     * @param inputCode
     * @return AuthResult (enum)
     */
    public synchronized AuthResult comparison(String toPhone, String inputCode) {

        // 인증번호가 없는 경우
        if (authentication.get(toPhone) == null) {
            return AuthResult.None;
        }

        LocalDateTime expiry = expiredAt.get(toPhone);
        // 시간이 만료된 경우 (Map 삭제)
        if (LocalDateTime.now().isAfter(expiry)) {
            log.info("expiry: {}", expiry);
            authentication.remove(toPhone);
            expiredAt.remove(toPhone);
            return AuthResult.EXPIRED;
        }



        // 6자리가 아닌 경우
        if (inputCode.length() != 6) {
            return AuthResult.INVALID_FORMAT;
        }

        // 입력값이 틀릴 경우
        if (!authentication.get(toPhone).equals(inputCode)) {
            // 6자리 숫자를 계속 대입해 맞히지 못하도록, 횟수를 넘기면 인증번호를 다시 받아야 함
            if (failCounts.merge(toPhone, 1, Integer::sum) >= MAX_FAIL_COUNT) {
                authentication.remove(toPhone);
                expiredAt.remove(toPhone);
            }
            return AuthResult.MISMATCH;
        }


        // 입력값이 맞을 경우 (Map 삭제)
        authentication.remove(toPhone);
        expiredAt.remove(toPhone);
        return AuthResult.SUCCESS;
    }

    /**
     * 인증에 성공한 번호에 인증 토큰 발급
     * @param phone 인증한 번호
     * @return 결제할 때 함께 보낼 토큰
     */
    @Override
    public String issueVerificationToken(String phone) {
        LocalDateTime now = LocalDateTime.now();
        verifiedPhones.values().removeIf(verified -> now.isAfter(verified.expiredAt()));

        String token = UUID.randomUUID().toString();
        verifiedPhones.put(token, new VerifiedPhone(phone, now.plusMinutes(VERIFIED_MINUTES)));
        return token;
    }

    /**
     * 해당 번호로 인증한 토큰인지 확인
     */
    @Override
    public boolean isVerified(String phone, String token) {
        VerifiedPhone verified = verifiedPhones.get(token);
        return verified != null && verified.phone().equals(phone) && LocalDateTime.now().isBefore(verified.expiredAt());
    }

    /**
     * 번호 형식과 하루 발송량을 확인하고 발송 횟수를 센다.
     */
    private synchronized void countSending(String toPhone) {
        if (toPhone == null || !toPhone.matches("01\\d{8,9}")) {
            throw new IllegalArgumentException("올바른 휴대폰 번호가 아닙니다.");
        }
        if (!countDate.equals(LocalDate.now())) {
            countDate = LocalDate.now();
            sentCounts.clear();
        }
        int total = sentCounts.values().stream().mapToInt(Integer::intValue).sum();
        if (total >= TOTAL_DAILY_LIMIT || sentCounts.getOrDefault(toPhone, 0) >= PHONE_DAILY_LIMIT) {
            throw new IllegalStateException("오늘 보낼 수 있는 문자 수를 넘었습니다.");
        }
        sentCounts.merge(toPhone, 1, Integer::sum);
    }

    /**
     * 영수증
     * @param uuid 결제내역 PK
     */
    public void receipt (String toPhone, String uuid) {
        // localdatetime  읽기 편하게 변환
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

        // PaymentDetails 들고오기
        PaymentDetailsEntity paymentDetails = paymentDetailsRepository.findById(uuid)
                .orElseThrow(() -> new NoSuchElementException("uuid를 찾을 수 없습니다"));
        if (paymentDetails.getCreateAt().isBefore(LocalDateTime.now().minusMinutes(VERIFIED_MINUTES))) {
            throw new IllegalStateException("영수증 문자는 결제 후 " + VERIFIED_MINUTES + "분 안에만 받을 수 있습니다.");
        }
        PaymentDetailsDTO paymentDetailsDTO = PaymentDetailsEntity.toDTO(paymentDetails);

        // ReservationDetails 들고오기
        ReservationDetailsVO reservationDetailsVO = reservationDetailsMapper.selectOneById(uuid);
        ReservationDetailsDTO reservationDetailsDTO = ReservationDetailsVO.toDTO(reservationDetailsVO);

//        paymentDetailsDTO.getReservation().getSchedule().getMovie().getTitle()

        // 상영관
        Long theaterNo = reservationDetailsDTO.getSchedule().getNo();
        // 인원수
        int personnel = reservationDetailsDTO.getSeatName().size();
        // 좌석 (List<String>)
        List<String> seatName = reservationDetailsDTO.getSeatName();
        // 시작시간
        LocalDateTime startAt1 = reservationDetailsDTO.getSchedule().getStartAt();
        String startAt = startAt1.format(formatter);
        // 종료시간
        LocalDateTime endAt1 = reservationDetailsDTO.getSchedule().getEndAt();
        String endAt = endAt1.format(formatter);
        // 등급
        Rating rating = reservationDetailsDTO.getSchedule().getMovie().getRating();
        // 제목
        String title = reservationDetailsDTO.getSchedule().getMovie().getTitle();
        // 결제 금액
        Long cost = paymentDetailsDTO.getCost();
        // 결제 시간
        LocalDateTime createAt1 = paymentDetailsDTO.getCreateAt();
        String createAt = createAt1.format(formatter);
        // 결제 수단
        Status status = paymentDetailsDTO.getStatus();

        String content = "상영관: %s관\n인원수: %d\n좌석: %s\n영화시작시간: %s\n영회종료시간: %s\n등급: %s\n제목: %s\n결제금액: %d원\n결제시간: %s\n예매번호: %s\n결제수단: %s\n"
                .formatted(theaterNo, personnel, seatName, startAt, endAt, rating.getConversion(), title, cost, createAt, uuid, status);
        log.info("content: {}", content);
        sendSms(toPhone, content);
    }

}
