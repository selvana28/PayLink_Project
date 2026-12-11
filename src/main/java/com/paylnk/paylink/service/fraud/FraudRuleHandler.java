package com.paylnk.paylink.service.fraud;

public interface FraudRuleHandler {
    void check(FraudCheckContext context);
}