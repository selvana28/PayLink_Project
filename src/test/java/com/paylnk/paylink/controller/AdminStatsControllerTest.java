package com.paylnk.paylink.controller;

import com.paylnk.paylink.service.AdminStatsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminStatsControllerTest {

    @Mock
    private AdminStatsService adminStatsService;

    @InjectMocks
    private AdminStatsController controller;

    @Test
    void shouldReturnDailyStatsForDate() {
        LocalDate date = LocalDate.of(2026, 12, 17);
        AdminStatsService.DailyAdminStats expected = new AdminStatsService.DailyAdminStats(
                date, 10L, new BigDecimal("1000.00"), new BigDecimal("25.00"),
                new BigDecimal("10.00"), 1L, 0L, 0L);
        when(adminStatsService.getDailyStats(date)).thenReturn(expected);

        ResponseEntity<AdminStatsService.DailyAdminStats> response = controller.dailyStats(date);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(expected, response.getBody());
    }
}
