package com.example.cinemakiosk.controller;

import com.example.cinemakiosk.domain.enums.Grade;
import org.springframework.http.HttpStatus;
import com.example.cinemakiosk.dto.*;
import com.example.cinemakiosk.service.*;

import com.example.cinemakiosk.dto.MovieDTO;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Log4j2
@RequestMapping("/api")
@RestController
@RequiredArgsConstructor
public class CustomerController {
    private final CustomerService customerService; // 고객 전용 조회/등록 로직
    private final SmsNurigoService smsNurigoService; // 전화번호 인증 확인

    @Operation(summary = "스케줄 전체 조회")
    @GetMapping("/schedule/list")
    public ResponseEntity<List<ScheduleDTO>> getScheduleList() {
        return ResponseEntity.ok(customerService.getScheduleList());
    }

    @Operation(summary = "스케줄 전체 조회(Mapper)")
    @GetMapping("/schedule/DTOlist")
    public ResponseEntity<List<ScheduleDTO>> getScheduleDTOList() {
        return ResponseEntity.ok(customerService.getScheduleDTOList());
    }

    @Operation(summary = "지정 영화에 해당하는 전체 스케줄 조회")
    @GetMapping("/schedule/{id}/movie")
    public ResponseEntity<List<ScheduleDTO>> getScheduleByMovie(@PathVariable Long id) {
        return ResponseEntity.ok(customerService.getScheduleListByMovieWithCustomer(id));
    }

    // 상영중인 영화 조회
    @Operation(summary = "오늘날짜에 스케쥴이 있는 영화 조회 (고객용)",
            description = "- 스케쥴을 조회해 영화정보를 불러오므로 영화정보의 start_at과 end_at은 노상관")
    @GetMapping("/movie/all")
    public ResponseEntity<List<MovieDTO>> readAll() {
        log.info("screening_period get...");
        List<MovieDTO> movieDTOList = customerService.getScreeningPeriodAllMovies();
        log.info("movieDTOList: {}", movieDTOList);
        return ResponseEntity.ok(movieDTOList);
    }

    // 단일 영화 조회 (고객 상세 페이지용)
    @Operation(summary = "단일 영화 조회", description = "movieId로 단일 영화 정보 조회")
    @GetMapping("/movie/{movieId}/readOne")
    public ResponseEntity<MovieDTO> getMovieById(@PathVariable Long movieId) {
        log.info("getMovieById get... id={}", movieId);
        return ResponseEntity.ok(customerService.getMovieById(movieId));
    }

    @Operation(summary = "회원 가입", description = "문자 인증에 성공하고 받은 토큰을 X-Verification-Token 헤더로 전송")
    @PostMapping("/member/{phone}")
    public ResponseEntity<MemberDTO> postMemberById(@PathVariable String phone,
            @RequestHeader(value = "X-Verification-Token", defaultValue = "") String verificationToken) {
        checkVerified(phone, verificationToken);
        customerService.createMember(new MemberDTO(phone, Grade.NORMAL, 0, null));
        return ResponseEntity.ok(customerService.getMember(phone));
    }

    @Operation(summary = "쿠폰 검증")
    @PostMapping("/coupon/auth")
    public ResponseEntity<CouponDTO> authCoupon(@RequestParam String couponNum) {
        return ResponseEntity.ok(customerService.authCoupon(couponNum));
    }

    @Operation(summary = "맴버 단일 조회", description = "문자 인증에 성공하고 받은 토큰을 X-Verification-Token 헤더로 전송")
    @GetMapping("/member/{phone}")
    public ResponseEntity<MemberDTO> getMemberById(@PathVariable String phone,
            @RequestHeader(value = "X-Verification-Token", defaultValue = "") String verificationToken) {
        checkVerified(phone, verificationToken);
        return ResponseEntity.ok(customerService.getMember(phone));
    }

    // 가입 여부도 알 수 없도록 회원을 조회하기 전에 확인
    private void checkVerified(String phone, String verificationToken) {
        if (!smsNurigoService.isVerified(phone, verificationToken)) {
            throw new IllegalArgumentException("전화번호 인증이 필요합니다.");
        }
    }

    @Operation(summary = "상영관 내용 객체타입 변수 확인")
    @GetMapping("/theater/dtoAll")
    public ResponseEntity<List<TheaterDTO>> getDTOAllTheater() {
        return ResponseEntity.ok(customerService.getTheaterDTOAll());
    }

    @Operation(summary = "상영관 전체 조회")
    @GetMapping("/theater/list")
    public ResponseEntity<List<TheaterDTO>> getAllTheater() {
        return ResponseEntity.ok(customerService.getTheaterAll());
    }

    @Operation(summary = "좌석정책 전체 조회")
    @GetMapping("/seat-policy/list")
    public ResponseEntity<List<SeatPolicyDTO>> getAllSeatPolicies() {
        return ResponseEntity.ok(customerService.readAllSeat());
    }

    @Operation(summary = "적림정책 전체 조회")
    @GetMapping("/bonus-policy/list")
    public ResponseEntity<List<BonusPolicyDTO>> getBonusPolicies() {
        return ResponseEntity.ok(customerService.getBonusPolicies());
    }

    @Operation(summary = "연령 할인 정책 조회 (고객용)",
            description = "conditionType = AGE 인 활성 정책만 반환. 인원 선택 화면의 청소년/경로 할인 표시에 사용")
    @GetMapping("/discount/age")
    public ResponseEntity<List<DiscountPolicyDTO>> getAgeDiscounts() {
        return ResponseEntity.ok()
                .body(customerService.getAgeDiscounts());
    }

    @Operation(summary = "시간 할인 정책 조회 (고객용)",
            description = "conditionType = TIME 인 활성 정책만 반환. 조조 할인 여부 판정에 사용")
    @GetMapping("/discount/time")
    public ResponseEntity<List<DiscountPolicyDTO>> getTimeDiscounts() {
        return ResponseEntity.ok()
                .body(customerService.getTimeDiscounts());
    }

}
