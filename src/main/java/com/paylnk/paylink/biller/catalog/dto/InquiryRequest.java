package com.paylnk.paylink.biller.catalog.dto;

import java.math.BigDecimal;
import java.util.Map;



public record InquiryRequest(Map<String, String> fields, BigDecimal amount) {}