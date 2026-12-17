package com.paylnk.paylink.biller.integration;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.dto.RequiredFieldDto;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.catalog.service.BillerCatalogService;
import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerInquiryRequest;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import com.paylnk.paylink.biller.integration.api.BillerPaymentRequest;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.biller.integration.factory.BillerAdapterFactory;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Service
public class BillerGateway {

    private final BillerServiceRepository services;
    private final BillerCatalogService catalog;
    private final BillerAdapterFactory factory;
    private final String callbackBaseUrl;

    public BillerGateway(
            BillerServiceRepository services,
            BillerCatalogService catalog,
            BillerAdapterFactory factory,
            @Value("${paylink.billers.callback-base-url:http://localhost:8080}") String callbackBaseUrl) {
        this.services = services;
        this.catalog = catalog;
        this.factory = factory;
        this.callbackBaseUrl = callbackBaseUrl;
    }

    public BillerInquiryResult inquire(Long serviceId, Map<String, String> fields, BigDecimal requestedAmount) {
        return inquire(loadUsableService(serviceId), fields, requestedAmount);
    }

    public BillerInquiryResult inquire(BillerService service, Map<String, String> fields, BigDecimal requestedAmount) {
        if (!service.isSupportsLiveInquiry()) {
            throw new PaylinkException("NO_LIVE_INQUIRY",
                    "No live inquiry is available for " + service.getName() + "; enter the amount from your bill",
                    HttpStatus.UNPROCESSABLE_CONTENT);
        }
        String subscriber = subscriberIdentifier(service, fields);
        BillerAdapter adapter = factory.forBiller(service.getBiller().getCode());
        return adapter.inquire(new BillerInquiryRequest(subscriber, requestedAmount));
    }

    public BillerPaymentResult submitPayment(Long serviceId, String paymentReference,
                                             String subscriberIdentifier, BigDecimal billAmount) {
        BillerService service = loadUsableService(serviceId);
        if (billAmount == null
                || billAmount.compareTo(service.getMinAmount()) < 0
                || billAmount.compareTo(service.getMaxAmount()) > 0) {
            throw new PaylinkException("AMOUNT_OUT_OF_RANGE",
                    "Amount must be between " + service.getMinAmount() + " and " + service.getMaxAmount()
                            + " EGP for " + service.getName(),
                    HttpStatus.UNPROCESSABLE_CONTENT);
        }
        String billerCode = service.getBiller().getCode();
        BillerAdapter adapter = factory.forBiller(billerCode);
        String callbackUrl = adapter.supportsCallbacks()
                ? callbackBaseUrl + "/api/v1/callbacks/" + billerCode
                : null;
        return adapter.submitPayment(new BillerPaymentRequest(paymentReference, subscriberIdentifier, billAmount, callbackUrl));
    }

    public BillerPaymentResult queryStatus(String billerCode, String paymentReference) {
        return factory.forBiller(billerCode).queryStatus(paymentReference);
    }

    public String subscriberIdentifier(BillerService service, Map<String, String> fields) {
        List<RequiredFieldDto> required = catalog.requiredFields(service);
        String first = null;
        for (RequiredFieldDto field : required) {
            String value = fields == null ? null : fields.get(field.name());
            if (value == null || value.isBlank()) {
                throw new PaylinkException("MISSING_FIELD", "Required field is missing: " + field.label()
                        + " (" + field.name() + ")", HttpStatus.BAD_REQUEST);
            }
            if (first == null) {
                first = value.trim();
            }
        }
        if (first == null) {
            throw new PaylinkException("SERVICE_MISCONFIGURED", "Service has no required fields", HttpStatus.CONFLICT);
        }
        return first;
    }

    public BillerService loadUsableService(Long serviceId) {
        BillerService service = services.findWithBillerById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));
        if (!service.isActive() || !service.getBiller().isActive()) {
            throw new PaylinkException("BILLER_DISABLED",
                    "Service " + service.getName() + " is not available for new payments", HttpStatus.CONFLICT);
        }
        return service;
    }
}