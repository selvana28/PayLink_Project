package com.paylnk.paylink.biller.catalog.service;

import com.paylnk.paylink.biller.catalog.domain.Biller;
import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.dto.BillerResponse;
import com.paylnk.paylink.biller.catalog.dto.BillerServiceResponse;
import com.paylnk.paylink.biller.catalog.dto.BillerWriteRequest;
import com.paylnk.paylink.biller.catalog.dto.RequiredFieldDto;
import com.paylnk.paylink.biller.catalog.dto.ServiceWriteRequest;
import com.paylnk.paylink.biller.catalog.repository.BillerRepository;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.biller.support.MiniJson;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class BillerCatalogService {

    private static final Pattern BILLER_CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,49}");
    private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");

    private final BillerRepository billerRepository;
    private final BillerServiceRepository serviceRepository;
    private final AccountService accountService;
    private final AuditService auditService;
    private final IntegrationAvailability integrations;

    public BillerCatalogService(
            BillerRepository billerRepository,
            BillerServiceRepository serviceRepository,
            AccountService accountService,
            AuditService auditService,
            IntegrationAvailability integrations
    ) {
        this.billerRepository = billerRepository;
        this.serviceRepository = serviceRepository;
        this.accountService = accountService;
        this.auditService = auditService;
        this.integrations = integrations;
    }

    @Transactional(readOnly = true)
    public List<BillerResponse> listActiveCatalog() {
        Map<Long, List<BillerServiceResponse>> byBiller = new LinkedHashMap<>();
        Map<Long, Biller> billers = new LinkedHashMap<>();
        for (BillerService s : serviceRepository.findAllActiveWithActiveBiller()) {
            billers.putIfAbsent(s.getBiller().getId(), s.getBiller());
            byBiller.computeIfAbsent(s.getBiller().getId(), k -> new ArrayList<>()).add(toResponse(s));
        }
        List<BillerResponse> result = new ArrayList<>();
        billers.forEach((id, b) -> result.add(toResponse(b, byBiller.get(id))));
        return result;
    }

    @Transactional(readOnly = true)
    public List<BillerResponse> listAllForAdmin() {
        List<BillerResponse> result = new ArrayList<>();
        for (Biller b : billerRepository.findAllByOrderByNameAsc()) {
            List<BillerServiceResponse> services = serviceRepository.findByBillerIdOrderByNameAsc(b.getId())
                    .stream().map(this::toResponse).toList();
            result.add(toResponse(b, services));
        }
        return result;
    }

    @Transactional
    public BillerResponse createBiller(BillerWriteRequest request) {
        Account admin = requireAdmin(request.actorAccountId());
        String code = request.code() == null ? "" : request.code().trim().toUpperCase(Locale.ROOT);
        if (!BILLER_CODE.matcher(code).matches()) {
            throw bad("INVALID_BILLER_CODE", "Biller code must be 2-50 characters: A-Z, 0-9 and _, starting with a letter");
        }
        if (billerRepository.existsByCode(code)) {
            throw new PaylinkException("DUPLICATE_BILLER", "Biller code already exists: " + code, HttpStatus.CONFLICT);
        }
        requireText(request.name(), "name");
        if (request.protocol() == null) {
            throw bad("INVALID_BILLER", "protocol is required");
        }

        Biller biller = new Biller();
        biller.setCode(code);
        biller.setName(request.name().trim());
        biller.setProtocol(request.protocol());
        // A biller without a deployed integration (adapter) must never receive payments.
        biller.setActive(integrations.isIntegrated(code));
        applyPromotion(biller, request);
        Biller saved = billerRepository.save(biller);

        audit(admin, "BILLER_CREATED", "BILLER", saved.getId(), request.reason(), null, snapshot(saved));
        return toResponse(saved, List.of());
    }

    @Transactional
    public BillerResponse updateBiller(Long billerId, BillerWriteRequest request) {
        Account admin = requireAdmin(request.actorAccountId());
        Biller biller = getBiller(billerId);
        String before = snapshot(biller);

        if (request.name() != null) {
            requireText(request.name(), "name");
            biller.setName(request.name().trim());
        }
        if (request.protocol() != null) {
            biller.setProtocol(request.protocol());
        }
        if (request.promoFeeZero() != null) {
            applyPromotion(biller, request);
        }
        Biller saved = billerRepository.save(biller);

        audit(admin, "BILLER_UPDATED", "BILLER", saved.getId(), request.reason(), before, snapshot(saved));
        return toResponse(saved, serviceRepository.findByBillerIdOrderByNameAsc(saved.getId())
                .stream().map(this::toResponse).toList());
    }

    /** A disabled biller cannot receive new payments. */
    @Transactional
    public BillerResponse setBillerActive(Long billerId, boolean active, Long actorAccountId, String reason) {
        Account admin = requireAdmin(actorAccountId);
        Biller biller = getBiller(billerId);
        if (active && !integrations.isIntegrated(biller.getCode())) {
            throw new PaylinkException("NO_INTEGRATION",
                    "Cannot enable " + biller.getCode() + ": no integration (adapter) is deployed for it",
                    HttpStatus.CONFLICT);
        }
        String before = snapshot(biller);
        biller.setActive(active);
        Biller saved = billerRepository.save(biller);

        audit(admin, active ? "BILLER_ENABLED" : "BILLER_DISABLED", "BILLER", saved.getId(), reason, before, snapshot(saved));
        return toResponse(saved, serviceRepository.findByBillerIdOrderByNameAsc(saved.getId())
                .stream().map(this::toResponse).toList());
    }

    @Transactional
    public BillerServiceResponse createService(Long billerId, ServiceWriteRequest request) {
        Account admin = requireAdmin(request.actorAccountId());
        Biller biller = getBiller(billerId);

        BillerService service = new BillerService();
        service.setBiller(biller);
        service.setActive(true);
        applyServiceFields(service, request, true);
        BillerService saved = serviceRepository.save(service);

        audit(admin, "BILLER_SERVICE_CREATED", "BILLER_SERVICE", saved.getId(), request.reason(), null, snapshot(saved));
        return toResponse(saved);
    }

    @Transactional
    public BillerServiceResponse updateService(Long serviceId, ServiceWriteRequest request) {
        Account admin = requireAdmin(request.actorAccountId());
        BillerService service = serviceRepository.findWithBillerById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));
        String before = snapshot(service);

        applyServiceFields(service, request, false);
        BillerService saved = serviceRepository.save(service);

        audit(admin, "BILLER_SERVICE_UPDATED", "BILLER_SERVICE", saved.getId(), request.reason(), before, snapshot(saved));
        return toResponse(saved);
    }

    @Transactional
    public BillerServiceResponse setServiceActive(Long serviceId, boolean active, Long actorAccountId, String reason) {
        Account admin = requireAdmin(actorAccountId);
        BillerService service = serviceRepository.findWithBillerById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found: " + serviceId));
        String before = snapshot(service);
        service.setActive(active);
        BillerService saved = serviceRepository.save(service);

        audit(admin, active ? "BILLER_SERVICE_ENABLED" : "BILLER_SERVICE_DISABLED", "BILLER_SERVICE",
                saved.getId(), reason, before, snapshot(saved));
        return toResponse(saved);
    }

    /** Names of the fields the customer must provide, in the order of the service definition. */
    public List<RequiredFieldDto> requiredFields(BillerService service) {
        List<RequiredFieldDto> fields = new ArrayList<>();
        Object parsed = MiniJson.parse(service.getRequiredFieldsJson());
        if (parsed instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object name = map.get("name");
                    Object label = map.get("label");
                    fields.add(new RequiredFieldDto(String.valueOf(name), label == null ? String.valueOf(name) : String.valueOf(label)));
                }
            }
        }
        return fields;
    }

    private Biller getBiller(Long id) {
        return billerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Biller not found: " + id));
    }

    private Account requireAdmin(Long actorAccountId) {
        if (actorAccountId == null) {
            throw bad("ACTOR_REQUIRED", "actorAccountId is required for admin actions");
        }
        Account actor = accountService.getAccount(actorAccountId);
        if (actor.getRole() != AccountRole.ADMIN) {
            throw new PaylinkException("ADMIN_ONLY", "Only an admin can manage billers and services", HttpStatus.FORBIDDEN);
        }
        return actor;
    }

    private void applyPromotion(Biller biller, BillerWriteRequest request) {
        boolean promo = Boolean.TRUE.equals(request.promoFeeZero());
        if (!promo) {
            biller.setPromoFeeZero(false);
            biller.setPromoStartAt(null);
            biller.setPromoEndAt(null);
            return;
        }
        Instant start = request.promoStartAt();
        Instant end = request.promoEndAt();
        if (start == null || end == null || !end.isAfter(start)) {
            throw bad("INVALID_PROMOTION", "A promotion needs a start and an end date, and the end must be after the start");
        }
        // Q8: only one promotion can be active at a time.
        Long self = biller.getId() == null ? -1L : biller.getId();
        if (!billerRepository.findOtherPromotionsNotEnded(self, Instant.now()).isEmpty()) {
            throw new PaylinkException("PROMOTION_ALREADY_ACTIVE",
                    "Another biller already has a promotion that has not ended", HttpStatus.CONFLICT);
        }
        biller.setPromoFeeZero(true);
        biller.setPromoStartAt(start);
        biller.setPromoEndAt(end);
    }

    private void applyServiceFields(BillerService s, ServiceWriteRequest r, boolean creating) {
        if (creating || r.name() != null) {
            requireText(r.name(), "name");
            s.setName(r.name().trim());
        }
        if (creating || r.category() != null) {
            if (r.category() == null) throw bad("INVALID_SERVICE", "category is required");
            s.setCategory(r.category());
        }
        if (creating || r.requiredFields() != null) {
            s.setRequiredFieldsJson(writeRequiredFields(r.requiredFields()));
        }
        if (creating || r.minAmount() != null) s.setMinAmount(nonNegative(r.minAmount(), "minAmount"));
        if (creating || r.maxAmount() != null) s.setMaxAmount(nonNegative(r.maxAmount(), "maxAmount"));
        if (s.getMaxAmount().compareTo(s.getMinAmount()) < 0) {
            throw bad("INVALID_SERVICE", "maxAmount must not be smaller than minAmount");
        }
        if (creating || r.feeType() != null) {
            if (r.feeType() == null) throw bad("INVALID_SERVICE", "feeType is required");
            s.setFeeType(r.feeType());
        }
        if (creating || r.feeValue() != null) s.setFeeValue(nonNegative(r.feeValue(), "feeValue"));
        if (r.minFee() != null) s.setMinFee(nonNegative(r.minFee(), "minFee"));
        if (creating || r.supportsLiveInquiry() != null) {
            s.setSupportsLiveInquiry(Boolean.TRUE.equals(r.supportsLiveInquiry()));
        }
    }

    private String writeRequiredFields(List<RequiredFieldDto> fields) {
        if (fields == null || fields.isEmpty()) {
            throw bad("INVALID_SERVICE", "A service needs at least one required field (for example meterNumber)");
        }
        List<Map<String, String>> out = new ArrayList<>();
        for (RequiredFieldDto f : fields) {
            if (f == null || f.name() == null || !FIELD_NAME.matcher(f.name()).matches()) {
                throw bad("INVALID_SERVICE", "Field names must be letters, digits and _ and start with a letter");
            }
            Map<String, String> m = new LinkedHashMap<>();
            m.put("name", f.name());
            m.put("label", f.label() == null || f.label().isBlank() ? f.name() : f.label().trim());
            out.add(m);
        }
        return MiniJson.write(out);
    }

    private static BigDecimal nonNegative(BigDecimal value, String field) {
        if (value == null || value.signum() < 0) {
            throw bad("INVALID_SERVICE", field + " must be zero or positive");
        }
        return value;
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw bad("INVALID_BILLER", field + " is required");
        }
    }

    private static PaylinkException bad(String code, String message) {
        return new PaylinkException(code, message, HttpStatus.BAD_REQUEST);
    }

    private void audit(Account admin, String action, String entityType, Long entityId, String reason, String oldValue, String newValue) {
        auditService.log(admin, ActorType.USER, action, entityType, String.valueOf(entityId),
                reason == null || reason.isBlank() ? "Admin catalog change" : reason, oldValue, newValue, null);
    }

    private String snapshot(Biller b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", b.getCode());
        m.put("name", b.getName());
        m.put("protocol", b.getProtocol());
        m.put("active", b.isActive());
        m.put("promoFeeZero", b.isPromoFeeZero());
        m.put("promoStartAt", b.getPromoStartAt());
        m.put("promoEndAt", b.getPromoEndAt());
        return MiniJson.write(m);
    }

    private String snapshot(BillerService s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", s.getName());
        m.put("category", s.getCategory());
        m.put("requiredFields", s.getRequiredFieldsJson());
        m.put("minAmount", s.getMinAmount());
        m.put("maxAmount", s.getMaxAmount());
        m.put("feeType", s.getFeeType());
        m.put("feeValue", s.getFeeValue());
        m.put("minFee", s.getMinFee());
        m.put("supportsLiveInquiry", s.isSupportsLiveInquiry());
        m.put("active", s.isActive());
        return MiniJson.write(m);
    }

    private BillerResponse toResponse(Biller b, List<BillerServiceResponse> services) {
        return new BillerResponse(b.getId(), b.getCode(), b.getName(), b.getProtocol(), b.isActive(),
                b.isPromoFeeZero(), b.getPromoStartAt(), b.getPromoEndAt(), services);
    }

    private BillerServiceResponse toResponse(BillerService s) {
        return new BillerServiceResponse(s.getId(), s.getBiller().getId(), s.getBiller().getCode(), s.getName(),
                s.getCategory(), requiredFields(s), s.getMinAmount(), s.getMaxAmount(), s.getFeeType(),
                s.getFeeValue(), s.getMinFee(), s.isSupportsLiveInquiry(), s.isActive());
    }
}