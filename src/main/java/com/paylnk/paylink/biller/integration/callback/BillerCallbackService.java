package com.paylnk.paylink.biller.integration.callback;

import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerCallback;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import com.paylnk.paylink.biller.support.MiniJson;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.service.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Receives asynchronous biller callbacks (TopUpNet), US-14 / hard case 6:
 * "Payment completes once; the second callback is ignored and logged."
 */
@Service
public class BillerCallbackService {

    private static final Logger log = LoggerFactory.getLogger(BillerCallbackService.class);

    private final BillerAdapterFactory factory;
    private final BillerCallbackRepository callbacks;
    private final ApplicationEventPublisher events;
    private final AuditService auditService;

    public BillerCallbackService(BillerAdapterFactory factory, BillerCallbackRepository callbacks,
                                 ApplicationEventPublisher events, AuditService auditService) {
        this.factory = factory;
        this.callbacks = callbacks;
        this.events = events;
        this.auditService = auditService;
    }

    @Transactional
    public CallbackOutcome process(String billerCode, String rawBody, Map<String, String> headers) {
        BillerAdapter adapter = factory.forBiller(billerCode);
        if (!adapter.supportsCallbacks()) {
            throw new PaylinkException("CALLBACK_NOT_SUPPORTED",
                    billerCode + " does not send callbacks", HttpStatus.NOT_FOUND);
        }
        BillerCallback callback = adapter.parseCallback(rawBody, headers);

        int inserted = callbacks.insertIfFirst(callback.billerCode(), callback.paymentReference(),
                callback.status().name(), callback.billerTransactionId(), rawBody);

        if (inserted == 0) {
            ignoreDuplicate(callback);
            return CallbackOutcome.DUPLICATE_IGNORED;
        }

        auditService.log(null, ActorType.SYSTEM, "BILLER_CALLBACK_RECEIVED", "PAYMENT",
                callback.paymentReference(),
                callback.billerCode() + " reported " + callback.status(), null, callback.status().name(), null);
        events.publishEvent(new BillerCallbackReceivedEvent(callback));
        return CallbackOutcome.ACCEPTED;
    }

    private void ignoreDuplicate(BillerCallback duplicate) {
        String firstStatus = callbacks.findByBillerCodeAndPaymentReference(duplicate.billerCode(), duplicate.paymentReference())
                .map(BillerCallbackRecord::getStatus).orElse("UNKNOWN");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("billerCode", duplicate.billerCode());
        details.put("firstCallbackStatus", firstStatus);
        details.put("duplicateCallbackStatus", duplicate.status().name());
        details.put("conflicting", !firstStatus.equals(duplicate.status().name()));

        log.warn("Duplicate callback ignored: biller={} reference={} first={} duplicate={}",
                duplicate.billerCode(), duplicate.paymentReference(), firstStatus, duplicate.status());
        auditService.logIndependent(null, ActorType.SYSTEM, "BILLER_CALLBACK_DUPLICATE_IGNORED", "PAYMENT",
                duplicate.paymentReference(), "Duplicate callback from " + duplicate.billerCode() + " ignored",
                MiniJson.write(details));
    }
}