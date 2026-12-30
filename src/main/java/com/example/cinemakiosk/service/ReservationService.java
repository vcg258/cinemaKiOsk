package com.example.cinemakiosk.service;

import com.example.cinemakiosk.dto.ReservationDetailsDTO;

import java.util.List;
import java.util.Map;

public interface ReservationService {
    //예매 진행
    ReservationDetailsDTO create(ReservationDetailsDTO reservationDetailsDTO);

    //스케줄에 락을 걸고 이미 예매된 좌석이 있으면 예외 발생 (트랜잭션의 첫 조회로 호출해야 함)
    void lockAndCheckSeats(Long scheduleId, List<String> seats);

    //특정 스케쥴 아이디에 대한 좌석 내역 전체 조회
    List<String> readAllReservationSeatByScheduleId(Long scheduleId);

    List<ReservationDetailsDTO> readSeatByMovieId(Long movieId);
}
