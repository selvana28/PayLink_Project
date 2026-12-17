package com.paylnk.paylink.controller;

import com.paylnk.paylink.dto.RefundRequestCreateRequest;
import com.paylnk.paylink.dto.RefundRequestResponse;
import com.paylnk.paylink.dto.RefundReviewRequest;
import com.paylnk.paylink.service.payment.RefundRequestService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class RefundRequestController {

    private final RefundRequestService refundRequestService;

    public RefundRequestController(RefundRequestService refundRequestService) {
        this.refundRequestService = refundRequestService;
    }

    /** Customer asks for a refund of a COMPLETED payment. */
    @PostMapping("/payments/{paymentId}/refund-requests")
    public ResponseEntity<RefundRequestResponse> create(@PathVariable Long paymentId,
                                                        @Valid @RequestBody RefundRequestCreateRequest request) {
        var saved = refundRequestService.request(paymentId, request.requesterAccountId(),
                request.amount(), request.reason());
        return ResponseEntity.status(HttpStatus.CREATED).body(RefundRequestResponse.from(saved));
    }

    /** Support approves or rejects a pending request. */
    @PostMapping("/refund-requests/{refundRequestId}/review")
    public ResponseEntity<RefundRequestResponse> review(@PathVariable Long refundRequestId,
                                                        @Valid @RequestBody RefundReviewRequest request) {
        var saved = refundRequestService.review(refundRequestId, request.reviewerAccountId(),
                request.approve(), request.note());
        return ResponseEntity.ok(RefundRequestResponse.from(saved));
    }
}