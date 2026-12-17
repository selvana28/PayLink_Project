package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import com.paylnk.paylink.biller.catalog.dto.RequiredFieldDto;
import com.paylnk.paylink.biller.catalog.service.BillerCatalogService;
import com.paylnk.paylink.biller.catalog.service.FeeQuotePort;
import com.paylnk.paylink.biller.integration.BillerGateway;
import com.paylnk.paylink.biller.integration.api.BillNotFoundException;
import com.paylnk.paylink.biller.integration.api.BillerPaymentResult;
import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PayRequest;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.AuditService;
import com.paylnk.paylink.service.WalletLedgerService;
import com.paylnk.paylink.service.payment.fee.CatalogFeeQuoter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Pay a bill (diagram 04). The orchestrator. It is deliberately NOT @Transactional: it runs the
 * transactions TX1..TX7 one after another (each in its own bean) and calls the biller in between,
 * where no database transaction may be open.
 *
 *   idempotency -> pre-checks (nothing created) -> fee -> TX1 -> TX2 (or TX3) -> TX4 -> biller -> TX5/6/7
 */
@Service
public class PaymentService {

    private final AccountService accountService;
    private final WalletLedgerService walletLedgerService;
    private final AuditService auditService;
    private final PaymentRepository paymentRepository;
    private final IdempotencyService idempotencyService;
    private final PayloadHasher payloadHasher;
    private final PaymentReferenceGenerator referenceGenerator;
    private final BillerGateway billerGateway;
    private final BillerCatalogService billerCatalog;
    private final CatalogFeeQuoter feeQuoter;
    private final PaymentIntakeTx intakeTx;
    private final PaymentSubmissionTx submissionTx;
    private final BillerSubmitter billerSubmitter;
    private final PaymentOutcomeHandler outcomeHandler;

    public PaymentService(AccountService accountService,
                          WalletLedgerService walletLedgerService,
                          AuditService auditService,
                          PaymentRepository paymentRepository,
                          IdempotencyService idempotencyService,
                          PayloadHasher payloadHasher,
                          PaymentReferenceGenerator referenceGenerator,
                          BillerGateway billerGateway,
                          BillerCatalogService billerCatalog,
                          CatalogFeeQuoter feeQuoter,
                          PaymentIntakeTx intakeTx,
                          PaymentSubmissionTx submissionTx,
                          BillerSubmitter billerSubmitter,
                          PaymentOutcomeHandler outcomeHandler) {
        this.accountService = accountService;
        this.walletLedgerService = walletLedgerService;
        this.auditService = auditService;
        this.paymentRepository = paymentRepository;
        this.idempotencyService = idempotencyService;
        this.payloadHasher = payloadHasher;
        this.referenceGenerator = referenceGenerator;
        this.billerGateway = billerGateway;
        this.billerCatalog = billerCatalog;
        this.feeQuoter = feeQuoter;
        this.intakeTx = intakeTx;
        this.submissionTx = submissionTx;
        this.billerSubmitter = billerSubmitter;
        this.outcomeHandler = outcomeHandler;
    }

    public PaymentResponse pay(PayRequest req) {
        // ---- shape of the request -------------------------------------------------------------
        if (req == null || req.billerServiceId() == null || req.payerAccountId() == null
                || req.amount() == null || isBlank(req.idempotencyKey()) || isBlank(req.subscriberIdentifier())) {
            throw new PaylinkException("INVALID_REQUEST",
                    "billerServiceId, subscriberIdentifier, amount, idempotencyKey and payerAccountId are required",
                    HttpStatus.BAD_REQUEST);
        }
        BigDecimal amount = req.amount();
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new PaylinkException("INVALID_AMOUNT",
                    "Amount must be positive with at most 2 decimals", HttpStatus.UNPROCESSABLE_CONTENT);
        }
        amount = amount.setScale(2);

        // ---- idempotency (lookup key = payer wallet + key) -------------------------------------
        Account payer = accountService.getAccount(req.payerAccountId());
        if (payer.getRole() != AccountRole.CUSTOMER) {
            throw refuse(payer, req, "INVALID_PAYER", "The payer must be a CUSTOMER account",
                    HttpStatus.UNPROCESSABLE_CONTENT);
        }
        Wallet payerWallet = walletLedgerService.getWalletByAccountId(payer.getId());
        Long walletId = payerWallet.getId();

        String hash = payloadHasher.hash(req.billerServiceId(), req.subscriberIdentifier(), amount,
                req.payerAccountId(), req.agentAccountId(), req.fields());

        Optional<Payment> replay = idempotencyService.findReplay(walletId, req.idempotencyKey(), hash);
        if (replay.isPresent()) {
            return PaymentResponse.from(replay.get());
        }

        // ---- pre-payment validation: nothing is created, held or charged yet ------------------
        if (req.agentAccountId() != null) {
            Account agent = accountService.getAccount(req.agentAccountId());
            if (agent.getRole() != AccountRole.AGENT) {
                throw refuse(payer, req, "INVALID_AGENT", "agentAccountId must belong to an AGENT",
                        HttpStatus.UNPROCESSABLE_CONTENT);
            }
            if (accountService.isAccountBlocked(agent.getId())) {
                throw refuse(payer, req, "ACCOUNT_BLOCKED", "Agent account is blocked", HttpStatus.FORBIDDEN);
            }
        }
        if (accountService.isAccountBlocked(payer.getId())) {
            throw refuse(payer, req, "ACCOUNT_BLOCKED", "Payer account is blocked", HttpStatus.FORBIDDEN);
        }

        BillerService service = loadService(payer, req);

        Map<String, String> fields = req.fields() == null ? Map.of() : req.fields();
        List<RequiredFieldDto> required = billerCatalog.requiredFields(service);
        if (service.isSupportsLiveInquiry()) {
            inquire(payer, req, service, amount, fields, required);
        } else {
            // The FIRST required field of a service is the subscriber identifier itself (catalog convention, see
            // BillerGateway.subscriberIdentifier); "fields" only carries the extra ones.
            for (int i = 1; i < required.size(); i++) {
                if (isBlank(fields.get(required.get(i).name()))) {
                    throw refuse(payer, req, "MISSING_FIELD", "Required field missing: " + required.get(i).name(),
                            HttpStatus.UNPROCESSABLE_CONTENT);
                }
            }
        }

        if (amount.compareTo(service.getMinAmount()) < 0 || amount.compareTo(service.getMaxAmount()) > 0) {
            throw refuse(payer, req, "INVALID_AMOUNT", "Amount must be between " + service.getMinAmount()
                    + " and " + service.getMaxAmount(), HttpStatus.UNPROCESSABLE_CONTENT);
        }

        FeeQuotePort.FeeQuote quote = feeQuoter.quote(service.getId(), amount);
        BigDecimal commission = feeQuoter.commission(quote.fee(), req.agentAccountId() != null);

        // ---- TX1: record the request ----------------------------------------------------------
        PaymentDraft draft = new PaymentDraft(referenceGenerator.next(), req.idempotencyKey(), hash, walletId,
                req.agentAccountId(), service.getId(), req.subscriberIdentifier().trim(), amount,
                quote.fee(), commission, quote.total());
        Payment created;
        try {
            created = intakeTx.createPayment(draft);
        } catch (DataIntegrityViolationException duplicate) {
            // A concurrent identical request won the INSERT: return its stored result.
            return PaymentResponse.from(
                    idempotencyService.findReplay(walletId, req.idempotencyKey(), hash).orElseThrow(() -> duplicate));
        }
        Long paymentId = created.getId();

        // ---- TX2 (checks + HOLD), or TX3 (rejected) ------------------------------------------
        try {
            intakeTx.holdFunds(paymentId);
        } catch (PaymentRejectedException rejected) {
            try {
                intakeTx.rejectPayment(paymentId, rejected.getCode(), rejected.getMessage());
            } catch (ConcurrentPaymentUpdateException ignored) {
                // The sweeper already abandoned this payment: it is REJECTED either way.
            }
            return reload(paymentId);
        } catch (ConcurrentPaymentUpdateException movedOn) {
            return reload(paymentId);
        }

        // ---- TX4: write-ahead, then the biller ------------------------------------------------
        Optional<DispatchTicket> ticket = submissionTx.markSentToBiller(paymentId, "SENT_TO_BILLER");
        if (ticket.isEmpty()) {
            return reload(paymentId); // another thread owns the submission: report the current status
        }
        BillerPaymentResult result = billerSubmitter.submit(ticket.get());

        // ---- TX5 / TX6 / TX7 ------------------------------------------------------------------
        outcomeHandler.afterSubmit(paymentId, result);
        return reload(paymentId);
    }

    public PaymentResponse getByReference(String paymentReference) {
        return PaymentResponse.from(paymentRepository.findByPaymentReference(paymentReference)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentReference)));
    }

    public PaymentResponse getById(Long paymentId) {
        return reload(paymentId);
    }

    // ------------------------------------------------------------------------------------------

    /** The service must exist and be usable (service AND biller active); otherwise the request is refused. */
    private BillerService loadService(Account payer, PayRequest req) {
        try {
            return billerGateway.loadUsableService(req.billerServiceId());
        } catch (ResourceNotFoundException e) {
            throw e;
        } catch (PaylinkException e) {
            throw refuse(payer, req, "SERVICE_UNAVAILABLE", e.getMessage(), HttpStatus.UNPROCESSABLE_CONTENT);
        }
    }

    /**
     * Live bill inquiry (nothing is created or held yet). The inquiry must be about the subscriber that will really
     * be paid: the first required field is always the request's subscriberIdentifier, whatever "fields" says.
     */
    private void inquire(Account payer, PayRequest req, BillerService service, BigDecimal amount,
                         Map<String, String> fields, List<RequiredFieldDto> required) {
        Map<String, String> effective = new HashMap<>(fields);
        if (!required.isEmpty()) {
            effective.put(required.get(0).name(), req.subscriberIdentifier().trim());
        }
        try {
            billerGateway.inquire(service, effective, amount);
        } catch (BillNotFoundException e) {
            throw refuse(payer, req, "INVALID_BILL", e.getMessage(), HttpStatus.UNPROCESSABLE_CONTENT);
        } catch (PaylinkException e) {
            if ("MISSING_FIELD".equals(e.getErrorCode())) {
                throw refuse(payer, req, "MISSING_FIELD", e.getMessage(), HttpStatus.UNPROCESSABLE_CONTENT);
            }
            throw unavailable();
        } catch (RuntimeException e) {
            throw unavailable();
        }
    }

    private static PaylinkException unavailable() {
        return new PaylinkException("SERVICE_UNAVAILABLE", "Service temporarily unavailable, please try again",
                HttpStatus.SERVICE_UNAVAILABLE);
    }

    private PaymentResponse reload(Long paymentId) {
        return PaymentResponse.from(paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId)));
    }

    /** A refused request creates no Payment; the refusal is audit-logged in its own transaction. */
    private PaylinkException refuse(Account payer, PayRequest req, String code, String message, HttpStatus status) {
        auditService.logIndependent(payer, ActorType.USER, "PAYMENT_REQUEST_REFUSED", "PAYMENT_REQUEST",
                cut(req.idempotencyKey(), 80), cut(code + ": " + message, 255), null);
        return new PaylinkException(code, message, status);
    }

    /** audit_logs.entity_id is 80 chars and reason 255; an idempotency key may be up to 120. */
    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
