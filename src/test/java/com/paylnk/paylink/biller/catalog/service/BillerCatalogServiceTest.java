package com.paylnk.paylink.biller.catalog.service;

import com.paylnk.paylink.biller.catalog.domain.Biller;
import com.paylnk.paylink.biller.catalog.domain.BillerProtocol;
import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.domain.FeeType;
import com.paylnk.paylink.biller.catalog.domain.ServiceCategory;
import com.paylnk.paylink.biller.catalog.dto.BillerResponse;
import com.paylnk.paylink.biller.catalog.dto.BillerServiceResponse;
import com.paylnk.paylink.biller.catalog.dto.BillerWriteRequest;
import com.paylnk.paylink.biller.catalog.dto.RequiredFieldDto;
import com.paylnk.paylink.biller.catalog.dto.ServiceWriteRequest;
import com.paylnk.paylink.biller.catalog.repository.BillerRepository;
import com.paylnk.paylink.biller.catalog.repository.BillerServiceRepository;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BillerCatalogServiceTest {

    @Mock private BillerRepository billerRepository;
    @Mock private BillerServiceRepository serviceRepository;
    @Mock private AccountService accountService;
    @Mock private AuditService auditService;
    @Mock private IntegrationAvailability integrations;

    @InjectMocks
    private BillerCatalogService catalogService;

    private Account adminAccount;
    private Account customerAccount;
    private Biller sampleBiller;
    private BillerService sampleService;

    @BeforeEach
    void setUp() {
        adminAccount = new Account();
        adminAccount.setId(1L);
        adminAccount.setRole(AccountRole.ADMIN);

        customerAccount = new Account();
        customerAccount.setId(2L);
        customerAccount.setRole(AccountRole.CUSTOMER);

        sampleBiller = new Biller();
        sampleBiller.setId(10L);
        sampleBiller.setCode("ELECTROCO");
        sampleBiller.setName("ElectroCo");
        sampleBiller.setProtocol(BillerProtocol.REST_JSON);
        sampleBiller.setActive(true);

        sampleService = new BillerService();
        sampleService.setId(100L);
        sampleService.setBiller(sampleBiller);
        sampleService.setName("Electricity Bill");
        sampleService.setCategory(ServiceCategory.ELECTRICITY);
        sampleService.setRequiredFieldsJson("[{\"name\":\"meterNumber\",\"label\":\"Meter Number\"}]");
        sampleService.setMinAmount(BigDecimal.TEN);
        sampleService.setMaxAmount(BigDecimal.valueOf(1000));
        sampleService.setFeeType(FeeType.FIXED);
        sampleService.setFeeValue(BigDecimal.valueOf(5));
        sampleService.setMinFee(BigDecimal.ZERO);
        sampleService.setSupportsLiveInquiry(true);
        sampleService.setActive(true);
    }

    @Test
    void listActiveCatalog_returnsGroupedBillers() {
        when(serviceRepository.findAllActiveWithActiveBiller()).thenReturn(List.of(sampleService));

        List<BillerResponse> result = catalogService.listActiveCatalog();

        assertEquals(1, result.size());
        assertEquals("ELECTROCO", result.get(0).code());
        assertEquals(1, result.get(0).services().size());
    }

    @Test
    void listAllForAdmin_returnsAllBillersWithServices() {
        when(billerRepository.findAllByOrderByNameAsc()).thenReturn(List.of(sampleBiller));
        when(serviceRepository.findByBillerIdOrderByNameAsc(10L)).thenReturn(List.of(sampleService));

        List<BillerResponse> result = catalogService.listAllForAdmin();

        assertEquals(1, result.size());
        assertEquals("ElectroCo", result.get(0).name());
    }

    @Test
    void createBiller_successWithPromotion() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(billerRepository.existsByCode("NEW_CO")).thenReturn(false);
        when(integrations.isIntegrated("NEW_CO")).thenReturn(true);
        when(billerRepository.findOtherPromotionsNotEnded(eq(-1L), any(Instant.class))).thenReturn(List.of());
        when(billerRepository.save(any(Biller.class))).thenAnswer(inv -> {
            Biller b = inv.getArgument(0);
            b.setId(20L);
            return b;
        });

        Instant start = Instant.now();
        Instant end = start.plusSeconds(3600);
        BillerWriteRequest req = new BillerWriteRequest(
                1L, "Initial setup", "new_co", "New Co", BillerProtocol.REST_JSON, true, start, end);

        BillerResponse res = catalogService.createBiller(req);

        assertEquals("NEW_CO", res.code());
        assertTrue(res.active());
        assertTrue(res.promoFeeZero());
        verify(auditService).log(eq(adminAccount), any(), eq("BILLER_CREATED"), eq("BILLER"), eq("20"), any(), any(), any(), any());
    }

    @Test
    void createBiller_validationFailures() {
        // Missing actor
        BillerWriteRequest noActor = new BillerWriteRequest(null, null, "CODE", "Name", BillerProtocol.REST_JSON, false, null, null);
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(noActor));

        // Non-admin actor
        when(accountService.getAccount(2L)).thenReturn(customerAccount);
        BillerWriteRequest nonAdmin = new BillerWriteRequest(2L, null, "CODE", "Name", BillerProtocol.REST_JSON, false, null, null);
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(nonAdmin));

        // Invalid code
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        BillerWriteRequest badCode = new BillerWriteRequest(1L, null, "1", "Name", BillerProtocol.REST_JSON, false, null, null);
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(badCode));

        // Duplicate code
        when(billerRepository.existsByCode("ELECTROCO")).thenReturn(true);
        BillerWriteRequest dup = new BillerWriteRequest(1L, null, "ELECTROCO", "Name", BillerProtocol.REST_JSON, false, null, null);
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(dup));

        // Missing name
        when(billerRepository.existsByCode("VALID")).thenReturn(false);
        BillerWriteRequest noName = new BillerWriteRequest(1L, null, "VALID", "  ", BillerProtocol.REST_JSON, false, null, null);
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(noName));

        // Missing protocol
        BillerWriteRequest noProtocol = new BillerWriteRequest(1L, null, "VALID", "Name", null, false, null, null);
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(noProtocol));
    }

    @Test
    void createBiller_promotionConflictsAndInvalidDates() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(billerRepository.existsByCode("PROMO_CO")).thenReturn(false);
        when(integrations.isIntegrated("PROMO_CO")).thenReturn(false);

        Instant now = Instant.now();
        // End before start
        BillerWriteRequest badDates = new BillerWriteRequest(
                1L, null, "PROMO_CO", "Promo Co", BillerProtocol.REST_JSON, true, now, now.minusSeconds(10));
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(badDates));

        // Another promotion already active
        when(billerRepository.findOtherPromotionsNotEnded(eq(-1L), any(Instant.class))).thenReturn(List.of(sampleBiller));
        BillerWriteRequest conflict = new BillerWriteRequest(
                1L, null, "PROMO_CO", "Promo Co", BillerProtocol.REST_JSON, true, now, now.plusSeconds(3600));
        assertThrows(PaylinkException.class, () -> catalogService.createBiller(conflict));
    }

    @Test
    void updateBiller_successAndNotFound() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(billerRepository.findById(99L)).thenReturn(Optional.empty());

        BillerWriteRequest req = new BillerWriteRequest(
                1L, "Update", null, "Updated Name", BillerProtocol.REST_JSON, false, null, null);
        assertThrows(ResourceNotFoundException.class, () -> catalogService.updateBiller(99L, req));

        when(billerRepository.findById(10L)).thenReturn(Optional.of(sampleBiller));
        when(billerRepository.save(any(Biller.class))).thenReturn(sampleBiller);
        when(serviceRepository.findByBillerIdOrderByNameAsc(10L)).thenReturn(List.of(sampleService));

        BillerResponse res = catalogService.updateBiller(10L, req);
        assertEquals("Updated Name", res.name());
        assertFalse(res.promoFeeZero());
    }

    @Test
    void setBillerActive_enableDisableAndNoIntegrationConflict() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(billerRepository.findById(10L)).thenReturn(Optional.of(sampleBiller));
        when(integrations.isIntegrated("ELECTROCO")).thenReturn(false);

        // Cannot enable without integration
        assertThrows(PaylinkException.class, () -> catalogService.setBillerActive(10L, true, 1L, "Enable"));

        // Disable succeeds
        when(billerRepository.save(any(Biller.class))).thenReturn(sampleBiller);
        when(serviceRepository.findByBillerIdOrderByNameAsc(10L)).thenReturn(List.of());
        BillerResponse disabled = catalogService.setBillerActive(10L, false, 1L, "Maintenance");
        assertFalse(disabled.active());
    }

    @Test
    void createAndUpdateService_success() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(billerRepository.findById(10L)).thenReturn(Optional.of(sampleBiller));
        when(serviceRepository.save(any(BillerService.class))).thenAnswer(inv -> {
            BillerService s = inv.getArgument(0);
            s.setId(101L);
            return s;
        });

        ServiceWriteRequest createReq = new ServiceWriteRequest(
                1L, "New service", "Water Bill", ServiceCategory.WATER,
                List.of(new RequiredFieldDto("accountId", "Account ID")),
                BigDecimal.ONE, BigDecimal.valueOf(500),
                FeeType.FIXED, BigDecimal.valueOf(2), BigDecimal.ZERO, true);

        BillerServiceResponse created = catalogService.createService(10L, createReq);
        assertEquals("Water Bill", created.name());

        // Update
        when(serviceRepository.findWithBillerById(100L)).thenReturn(Optional.of(sampleService));
        BillerServiceResponse updated = catalogService.updateService(100L, createReq);
        assertEquals("Water Bill", updated.name());
    }

    @Test
    void createService_validationFailures() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(billerRepository.findById(10L)).thenReturn(Optional.of(sampleBiller));

        // Empty required fields
        ServiceWriteRequest noFields = new ServiceWriteRequest(
                1L, null, "S", ServiceCategory.ELECTRICITY, List.of(), BigDecimal.ONE, BigDecimal.TEN,
                FeeType.FIXED, BigDecimal.ONE, BigDecimal.ZERO, false);
        assertThrows(PaylinkException.class, () -> catalogService.createService(10L, noFields));

        // Invalid field name
        ServiceWriteRequest badField = new ServiceWriteRequest(
                1L, null, "S", ServiceCategory.ELECTRICITY, List.of(new RequiredFieldDto("1bad", "Bad")),
                BigDecimal.ONE, BigDecimal.TEN, FeeType.FIXED, BigDecimal.ONE, BigDecimal.ZERO, false);
        assertThrows(PaylinkException.class, () -> catalogService.createService(10L, badField));

        // maxAmount < minAmount
        ServiceWriteRequest badAmounts = new ServiceWriteRequest(
                1L, null, "S", ServiceCategory.ELECTRICITY, List.of(new RequiredFieldDto("meter", "")),
                BigDecimal.valueOf(100), BigDecimal.TEN, FeeType.FIXED, BigDecimal.ONE, BigDecimal.ZERO, false);
        assertThrows(PaylinkException.class, () -> catalogService.createService(10L, badAmounts));
    }

    @Test
    void setServiceActive_successAndNotFound() {
        when(accountService.getAccount(1L)).thenReturn(adminAccount);
        when(serviceRepository.findWithBillerById(999L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> catalogService.setServiceActive(999L, false, 1L, null));

        when(serviceRepository.findWithBillerById(100L)).thenReturn(Optional.of(sampleService));
        when(serviceRepository.save(any(BillerService.class))).thenReturn(sampleService);
        BillerServiceResponse res = catalogService.setServiceActive(100L, false, 1L, "Pause");
        assertFalse(res.active());
    }
}