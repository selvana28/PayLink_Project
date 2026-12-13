package com.paylnk.paylink.biller.catalog.service;

import java.math.BigDecimal;

public interface FeeQuotePort {

    record FeeQuote(BigDecimal fee, BigDecimal total) {}

    FeeQuote quote(Long serviceId, BigDecimal billAmount);
}