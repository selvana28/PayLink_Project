package com.paylnk.paylink.service.payment;

import org.springframework.stereotype.Component;
import java.util.UUID;

/** The unique reference sent to the biller. It is also the biller's de-duplication key. */
@Component
public class PaymentReferenceGenerator {

    public String next() {
        return "PAY-" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
    }
}
