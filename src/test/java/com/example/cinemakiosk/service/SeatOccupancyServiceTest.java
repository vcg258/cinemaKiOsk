package com.example.cinemakiosk.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class SeatOccupancyServiceTest {
    private static final Long SCHEDULE_ID = 1L;

    private final SeatOccupancyService service = new SeatOccupancyService(new ObjectMapper());

    @Test
    @DisplayName("다른 사용자가 점유한 좌석은 제외하고 나머지만 점유된다")
    void reserveExcludesSeatsTakenByOthers() throws Exception {
        service.reserve("userA", SCHEDULE_ID, List.of("C1"));
        service.reserve("userB", SCHEDULE_ID, List.of("C1", "C2"));

        assertThat(service.findUserOccupancy(SCHEDULE_ID, "userA").orElseThrow().getSeats()).containsExactly("C1");
        assertThat(service.findUserOccupancy(SCHEDULE_ID, "userB").orElseThrow().getSeats()).containsExactly("C2");
    }

    @Test
    @DisplayName("본인이 점유한 좌석은 다시 요청해도 유지된다")
    void reserveKeepsOwnSeats() throws Exception {
        service.reserve("userA", SCHEDULE_ID, List.of("C1"));
        service.reserve("userA", SCHEDULE_ID, List.of("C1", "C2"));

        assertThat(service.extractAllSeats(SCHEDULE_ID)).containsExactly("C1", "C2");
    }

    @Test
    @DisplayName("두 사용자가 같은 좌석을 동시에 선택하면 한 명만 점유한다")
    void concurrentReserveGrantsOnlyOne() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (long scheduleId = 100; scheduleId < 1100; scheduleId++) {
                long id = scheduleId;
                CyclicBarrier start = new CyclicBarrier(2);
                List<Callable<Void>> tasks = List.of(
                        () -> { start.await(); service.reserve("userA", id, List.of("C1")); return null; },
                        () -> { start.await(); service.reserve("userB", id, List.of("C1")); return null; });
                for (Future<Void> result : pool.invokeAll(tasks)) {
                    result.get();
                }
                assertThat(service.extractAllSeats(id)).containsExactly("C1");
            }
        }
    }
}
