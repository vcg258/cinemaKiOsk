package com.example.cinemakiosk.repository;

import com.example.cinemakiosk.domain.ScheduleEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ScheduleRepository extends JpaRepository<ScheduleEntity, Long> {
    // 스케줄에서 지정영화만 전체 조회하기 위한 메서드
    List<ScheduleEntity> findByMovieEntity_MovieId(Long movieId);

    // 영화에 해당하는 스케줄 조회(현재시간으로부터 이후 스케줄만 조회함, 활성화 여부도 True)
    List<ScheduleEntity> findByMovieEntity_MovieIdAndStartAtAfterAndActivationTrue(Long movieId, LocalDateTime now);

    // 같은 스케줄의 예매를 한 건씩 처리하기 위한 비관적 락 조회 (SELECT ... FOR UPDATE)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ScheduleEntity s where s.id = :id")
    Optional<ScheduleEntity> findByIdForUpdate(Long id);

    // 스케줄 오늘 포함 이후 날짜 전체 조회
    List<ScheduleEntity> findAllByEndAtAfter(LocalDateTime now);
}
