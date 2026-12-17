package com.paylnk.paylink.service.payment;

import java.math.BigDecimal;

/** What is needed to call the biller, copied out of the transaction so no entity leaks outside it. */
public record DispatchTicket(Long paymentId, String paymentReference, Long billerServiceId,
                             String subscriberIdentifier, BigDecimal billAmount) {
}
