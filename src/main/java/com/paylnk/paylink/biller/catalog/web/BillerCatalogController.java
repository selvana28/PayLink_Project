package com.paylnk.paylink.biller.catalog.web;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.dto.BillerResponse;
import com.paylnk.paylink.biller.catalog.dto.InquiryRequest;
import com.paylnk.paylink.biller.catalog.dto.InquiryResponse;
import com.paylnk.paylink.biller.catalog.service.FeeQuotePort;
import com.paylnk.paylink.biller.integration.BillerGateway;
import com.paylnk.paylink.biller.integration.api.BillerInquiryResult;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.paylnk.paylink.biller.catalog.service.BillerCatalogService;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/billers")
public class BillerCatalogController {

    private final BillerCatalogService catalogService;
    private final BillerGateway gateway;
    private final ObjectProvider<FeeQuotePort> feeQuotePort;

    public BillerCatalogController(BillerCatalogService catalogService, BillerGateway gateway,
                                   ObjectProvider<FeeQuotePort> feeQuotePort) {
        this.catalogService = catalogService;
        this.gateway = gateway;
        this.feeQuotePort = feeQuotePort;
    }

    @GetMapping
    public ResponseEntity<List<BillerResponse>> catalog() {
        return ResponseEntity.ok(catalogService.listActiveCatalog());
    }

    @PostMapping("/services/{serviceId}/inquiry")
    public ResponseEntity<InquiryResponse> inquiry(@PathVariable Long serviceId, @RequestBody InquiryRequest request) {
        BillerService service = gateway.loadUsableService(serviceId);
        BillerInquiryResult bill = gateway.inquire(service, request.fields(), request.amount());

        BigDecimal fee = null;
        BigDecimal total = null;
        FeeQuotePort quoter = feeQuotePort.getIfAvailable();
        if (quoter != null && bill.amountDue() != null) {
            FeeQuotePort.FeeQuote quote = quoter.quote(serviceId, bill.amountDue());
            fee = quote.fee();
            total = quote.total();
        }
        return ResponseEntity.ok(new InquiryResponse(serviceId, service.getBiller().getCode(), bill.subscriberIdentifier(),
                bill.customerName(), bill.amountDue(), bill.currency(), bill.billerReference(), fee, total));
    }
}