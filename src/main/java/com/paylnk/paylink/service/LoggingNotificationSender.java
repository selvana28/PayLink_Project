package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// Default sender: only logs. Registered as a fallback bean in FallbackLookupConfig (not component-scanned).
public class LoggingNotificationSender implements NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationSender.class);

    @Override
    public void send(Notification notification) {
        log.info("Dispatched notification id={} channel={} template={} accountId={} paymentId={}",
                notification.getId(),
                notification.getChannel(),
                notification.getTemplateCode(),
                notification.getAccountId(),
                notification.getPaymentId());
    }
}