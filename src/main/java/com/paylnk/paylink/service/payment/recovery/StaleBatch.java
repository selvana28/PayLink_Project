package com.paylnk.paylink.service.payment.recovery;

import com.paylnk.paylink.service.payment.DispatchTicket;

import java.util.List;

/** What the sweeper's transaction decided; the biller calls and refunds happen after it commits. */
public record StaleBatch(List<DispatchTicket> resubmit, List<Long> refund, int abandoned, int movedToUnknown) {
}
