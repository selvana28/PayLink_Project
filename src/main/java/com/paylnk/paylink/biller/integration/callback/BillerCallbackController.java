package com.paylnk.paylink.biller.integration.callback;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/callbacks")
public class BillerCallbackController {

    private final BillerCallbackService callbackService;

    public BillerCallbackController(BillerCallbackService callbackService) {
        this.callbackService = callbackService;
    }

    @PostMapping("/{billerCode}")
    public ResponseEntity<Map<String, String>> receive(
            @PathVariable String billerCode,
            @RequestBody String rawBody,
            @RequestHeader Map<String, String> headers
    ) {
        Map<String, String> lowerCaseHeaders = new HashMap<>();
        headers.forEach((k, v) -> lowerCaseHeaders.put(k.toLowerCase(), v));
        CallbackOutcome outcome = callbackService.process(billerCode, rawBody, lowerCaseHeaders);
        return ResponseEntity.ok(Map.of("result", outcome.name()));
    }
}