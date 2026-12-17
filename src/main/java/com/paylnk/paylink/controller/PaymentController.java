package com.paylnk.paylink.controller;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PayRequest;
import com.paylnk.paylink.dto.PaymentResolveRequest;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.service.payment.PaymentResolutionService;
import com.paylnk.paylink.service.payment.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentService paymentService;
    private final PaymentResolutionService resolutionService;

    public PaymentController(PaymentService paymentService, PaymentResolutionService resolutionService) {
        this.paymentService = paymentService;
        this.resolutionService = resolutionService;
    }

    
    @PostMapping
    public ResponseEntity<PaymentResponse> pay(@Valid @RequestBody PayRequest request) {
        PaymentResponse response = paymentService.pay(request);
        HttpStatus status = response.status() == PaymentStatus.REJECTED
                ? HttpStatus.UNPROCESSABLE_CONTENT : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }

    @GetMapping("/{paymentReference}")
    public ResponseEntity<PaymentResponse> get(@PathVariable String paymentReference) {
        return ResponseEntity.ok(paymentService.getByReference(paymentReference));
    }

    /** Support "Review & Resolve" for a payment that is still UNKNOWN. */
    @PostMapping("/{paymentId}/resolve")
    public ResponseEntity<PaymentResponse> resolve(@PathVariable Long paymentId,
                                                   @Valid @RequestBody PaymentResolveRequest request) {
        return ResponseEntity.ok(resolutionService.resolve(paymentId, request.actorAccountId(),
                request.outcome(), request.reason(), request.receiptReference()));
    }
}