package com.paylnk.paylink.controller;

import com.paylnk.paylink.service.AdminStatsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/admin/stats")
public class AdminStatsController {

    private final AdminStatsService adminStatsService;

    public AdminStatsController(AdminStatsService adminStatsService) {
        this.adminStatsService = adminStatsService;
    }

    @GetMapping("/daily")
    public ResponseEntity<AdminStatsService.DailyAdminStats> dailyStats(
            @RequestParam(required = false) LocalDate date) {
        return ResponseEntity.ok(adminStatsService.getDailyStats(date));
    }
}
