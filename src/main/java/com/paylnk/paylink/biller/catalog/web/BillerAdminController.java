package com.paylnk.paylink.biller.catalog.web;

import com.paylnk.paylink.biller.catalog.dto.BillerResponse;
import com.paylnk.paylink.biller.catalog.dto.BillerServiceResponse;
import com.paylnk.paylink.biller.catalog.dto.BillerWriteRequest;
import com.paylnk.paylink.biller.catalog.dto.ServiceWriteRequest;
import com.paylnk.paylink.biller.catalog.service.BillerCatalogService;
import com.paylnk.paylink.dto.AdminActionRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/billers")
public class BillerAdminController {

    private final BillerCatalogService catalogService;

    public BillerAdminController(BillerCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    public ResponseEntity<List<BillerResponse>> listAll() {
        return ResponseEntity.ok(catalogService.listAllForAdmin());
    }

    @PostMapping
    public ResponseEntity<BillerResponse> createBiller(@RequestBody BillerWriteRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createBiller(request));
    }

    @PutMapping("/{billerId}")
    public ResponseEntity<BillerResponse> updateBiller(@PathVariable Long billerId, @RequestBody BillerWriteRequest request) {
        return ResponseEntity.ok(catalogService.updateBiller(billerId, request));
    }

    @PostMapping("/{billerId}/disable")
    public ResponseEntity<BillerResponse> disableBiller(@PathVariable Long billerId, @RequestBody AdminActionRequest request) {
        return ResponseEntity.ok(catalogService.setBillerActive(billerId, false, request.actorAccountId(), request.reason()));
    }

    @PostMapping("/{billerId}/enable")
    public ResponseEntity<BillerResponse> enableBiller(@PathVariable Long billerId, @RequestBody AdminActionRequest request) {
        return ResponseEntity.ok(catalogService.setBillerActive(billerId, true, request.actorAccountId(), request.reason()));
    }

    @PostMapping("/{billerId}/services")
    public ResponseEntity<BillerServiceResponse> createService(@PathVariable Long billerId, @RequestBody ServiceWriteRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createService(billerId, request));
    }

    @PutMapping("/services/{serviceId}")
    public ResponseEntity<BillerServiceResponse> updateService(@PathVariable Long serviceId, @RequestBody ServiceWriteRequest request) {
        return ResponseEntity.ok(catalogService.updateService(serviceId, request));
    }

    @PostMapping("/services/{serviceId}/disable")
    public ResponseEntity<BillerServiceResponse> disableService(@PathVariable Long serviceId, @RequestBody AdminActionRequest request) {
        return ResponseEntity.ok(catalogService.setServiceActive(serviceId, false, request.actorAccountId(), request.reason()));
    }

    @PostMapping("/services/{serviceId}/enable")
    public ResponseEntity<BillerServiceResponse> enableService(@PathVariable Long serviceId, @RequestBody AdminActionRequest request) {
        return ResponseEntity.ok(catalogService.setServiceActive(serviceId, true, request.actorAccountId(), request.reason()));
    }
}