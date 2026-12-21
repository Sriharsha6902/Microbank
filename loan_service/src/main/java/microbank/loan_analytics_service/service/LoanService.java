package microbank.loan_analytics_service.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import microbank.common.enums.CommonEnums;
import microbank.common.events.LoanEvent;
import microbank.common.kafka.KafkaTopics;
import microbank.common.util.MoneyUtils;
import microbank.common.util.SnowFlakeGen;
import microbank.loan_analytics_service.client.LoanAccountClient;
import microbank.loan_analytics_service.dto.LoanApplyRequest;
import microbank.loan_analytics_service.dto.LoanRepaymentRequest;
import microbank.loan_analytics_service.dto.LoanResponse;
import microbank.loan_analytics_service.entity.LoanEntity;
import microbank.loan_analytics_service.entity.OutboxEventEntity;
import microbank.loan_analytics_service.enums.LoanStatus;
import microbank.loan_analytics_service.repository.LoanRepo;
import microbank.loan_analytics_service.repository.OutboxEventRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class LoanService {
    private final LoanRepo loanRepo;
    private final OutboxEventRepo outboxRepo;
    private final LoanAccountClient accountClient;
    private final ObjectMapper objectMapper;
    private final SnowFlakeGen idGen;

    public LoanService(LoanRepo loanRepo,
                       OutboxEventRepo outboxRepo,
                       LoanAccountClient accountClient,
                       ObjectMapper objectMapper,
                       @Value("${snowflake.node-id:-1}") long nodeId) {
        this.loanRepo = loanRepo;
        this.outboxRepo = outboxRepo;
        this.accountClient = accountClient;
        this.objectMapper = objectMapper;
        this.idGen = new SnowFlakeGen(SnowFlakeGen.resolveNodeId(nodeId, System.getenv("HOSTNAME")));
    }

    @Transactional
    public LoanResponse applyForLoan(LoanApplyRequest req) {
        BigDecimal principal = MoneyUtils.requirePositive(req.principalAmount());
        BigDecimal rate = MoneyUtils.requireNonNegative(req.annualInterestRate());
        BigDecimal emi = calculateMonthlyEmi(principal, rate, req.tenureMonths());
        Instant now = Instant.now();

        LoanEntity saved = loanRepo.save(LoanEntity.builder()
                .loanId("LN-" + idGen.createEntityId())
                .accountId(req.accountId())
                .principalAmount(principal)
                .outstandingBalance(principal)
                .annualInterestRate(rate)
                .tenureMonths(req.tenureMonths())
                .monthlyEmi(emi)
                .status(LoanStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build());
        enqueueOutbox(CommonEnums.LOAN_CREATED.getValue(), saved, principal, accountClient.fetchEmail(saved.getAccountId()));
        return toResponse(saved);
    }

    @Transactional
    public LoanResponse approveLoan(String loanId) {
        LoanEntity loan = findLoan(loanId);
        if (loan.getStatus() != LoanStatus.PENDING) {
            throw new IllegalStateException("Only PENDING loans can be approved");
        }
        loan.setStatus(LoanStatus.APPROVED);
        loan.setUpdatedAt(Instant.now());
        return toResponse(loanRepo.save(loan));
    }

    @Transactional
    public LoanResponse disburseLoan(String loanId) {
        LoanEntity loan = findLoan(loanId);
        if (loan.getStatus() != LoanStatus.APPROVED) {
            throw new IllegalStateException("Only APPROVED loans can be disbursed");
        }
        accountClient.credit(loan.getAccountId(), loan.getPrincipalAmount(), loan.getLoanId() + "-DISB",
                "Loan disbursement " + loan.getLoanId());
        loan.setStatus(LoanStatus.DISBURSED);
        loan.setUpdatedAt(Instant.now());
        LoanEntity saved = loanRepo.save(loan);
        enqueueOutbox(CommonEnums.LOAN_DISBURSED.getValue(), saved, saved.getPrincipalAmount(),
                accountClient.fetchEmail(saved.getAccountId()));
        return toResponse(saved);
    }

    @Transactional
    public LoanResponse repayLoan(String loanId, LoanRepaymentRequest req) {
        LoanEntity loan = findLoan(loanId);
        if (loan.getStatus() != LoanStatus.DISBURSED) {
            throw new IllegalStateException("Only DISBURSED loans can accept repayments");
        }
        BigDecimal payment = MoneyUtils.requirePositive(req.amount());
        if (payment.compareTo(loan.getOutstandingBalance()) > 0) {
            throw new IllegalArgumentException("Repayment exceeds outstanding balance: " + loan.getOutstandingBalance());
        }
        String paymentRef = loan.getLoanId() + "-REP-" + UUID.randomUUID();
        accountClient.debit(loan.getAccountId(), payment, paymentRef, "Loan repayment " + loan.getLoanId());
        BigDecimal remaining = MoneyUtils.normalize(loan.getOutstandingBalance().subtract(payment));
        if (remaining.compareTo(BigDecimal.ZERO) == 0) {
            loan.setOutstandingBalance(MoneyUtils.ZERO);
            loan.setStatus(LoanStatus.REPAID);
        } else {
            loan.setOutstandingBalance(remaining);
        }
        loan.setUpdatedAt(Instant.now());
        LoanEntity saved = loanRepo.save(loan);
        enqueueOutbox(CommonEnums.LOAN_REPAID.getValue(), saved, payment, accountClient.fetchEmail(saved.getAccountId()));
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public LoanResponse getLoan(String loanId) {
        return toResponse(findLoan(loanId));
    }

    @Transactional(readOnly = true)
    public List<LoanResponse> getLoansByAccount(String accountId) {
        return loanRepo.findByAccountIdOrderByCreatedAtDesc(accountId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<LoanResponse> getLoansByAccountPaged(String accountId, Pageable pageable) {
        return loanRepo.findByAccountIdOrderByCreatedAtDesc(accountId, pageable).map(this::toResponse);
    }

    public BigDecimal calculateMonthlyEmi(BigDecimal principal, BigDecimal annualRatePercent, int tenureMonths) {
        if (tenureMonths <= 0) {
            throw new IllegalArgumentException("tenureMonths must be positive");
        }
        BigDecimal p = MoneyUtils.requirePositive(principal);
        if (annualRatePercent.compareTo(BigDecimal.ZERO) == 0) {
            return p.divide(BigDecimal.valueOf(tenureMonths), MoneyUtils.SCALE, RoundingMode.HALF_EVEN);
        }
        MathContext mc = MathContext.DECIMAL128;
        BigDecimal r = annualRatePercent.divide(BigDecimal.valueOf(1200), mc);
        BigDecimal factor = BigDecimal.ONE.add(r, mc).pow(tenureMonths, mc);
        BigDecimal numerator = p.multiply(r, mc).multiply(factor, mc);
        BigDecimal denominator = factor.subtract(BigDecimal.ONE, mc);
        return numerator.divide(denominator, MoneyUtils.SCALE, RoundingMode.HALF_EVEN);
    }

    private LoanEntity findLoan(String loanId) {
        return loanRepo.findById(loanId)
                .orElseThrow(() -> new IllegalArgumentException("Loan not found: " + loanId));
    }

    private void enqueueOutbox(String eventType, LoanEntity loan, BigDecimal amount, String email) {
        String eventId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        LoanEvent event = new LoanEvent(eventId, eventType, loan.getLoanId(), loan.getAccountId(),
                amount, loan.getStatus().name(), email, now);
        try {
            outboxRepo.save(OutboxEventEntity.builder()
                    .eventId(eventId)
                    .topic(KafkaTopics.LOAN_EVENTS)
                    .eventKey(loan.getLoanId())
                    .eventType(eventType)
                    .payloadJson(objectMapper.writeValueAsString(event))
                    .published(false)
                    .createdAt(now)
                    .build());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize loan outbox event", ex);
        }
    }

    private LoanResponse toResponse(LoanEntity l) {
        return new LoanResponse(l.getLoanId(), l.getAccountId(), l.getPrincipalAmount(), l.getOutstandingBalance(),
                l.getAnnualInterestRate(), l.getTenureMonths(), l.getMonthlyEmi(),
                l.getStatus(), l.getCreatedAt(), l.getUpdatedAt());
    }
}
