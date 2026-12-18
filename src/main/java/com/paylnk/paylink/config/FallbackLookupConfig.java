package com.paylnk.paylink.config;

import com.paylnk.paylink.service.AdminStatsService;
import com.paylnk.paylink.service.LoggingNotificationSender;
import com.paylnk.paylink.service.NotificationSender;
import com.paylnk.paylink.service.ReconciliationPaymentLookup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDate;
import java.util.List;

// Empty defaults so the application starts before Payment Processing (Person 2) provides the real
// implementations. As soon as a real bean exists, these are skipped.
@Configuration
public class FallbackLookupConfig {

    private static final Logger log = LoggerFactory.getLogger(FallbackLookupConfig.class);

    @Bean
    @ConditionalOnMissingBean(ReconciliationPaymentLookup.class)
    public ReconciliationPaymentLookup emptyReconciliationPaymentLookup() {
        return (billerId, runDate) -> {
            log.warn("No ReconciliationPaymentLookup implementation found: reconciling against an empty payment list");
            return List.of();
        };
    }

    @Bean
    @ConditionalOnMissingBean(AdminStatsService.DailyFinancialStatsLookup.class)
    public AdminStatsService.DailyFinancialStatsLookup emptyDailyFinancialStatsLookup() {
        return (LocalDate date) -> AdminStatsService.DailyFinancialTotals.empty();
    }

    // Default notification sender (logs only) until a real SMS/email/push provider bean is added.
    // Must be a @Bean method: @ConditionalOnMissingBean is not reliable on component-scanned classes.
    @Bean
    @ConditionalOnMissingBean(NotificationSender.class)
    public NotificationSender loggingNotificationSender() {
        return new LoggingNotificationSender();
    }
}
