package microbank.loan_analytics_service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import microbank.loan_analytics_service.client.LoanAccountClient;
import microbank.loan_analytics_service.dto.LoanApplyRequest;
import microbank.loan_analytics_service.dto.LoanRepaymentRequest;
import microbank.loan_analytics_service.dto.LoanResponse;
import microbank.loan_analytics_service.entity.LoanEntity;
import microbank.loan_analytics_service.entity.OutboxEventEntity;
import microbank.loan_analytics_service.enums.LoanStatus;
import microbank.loan_analytics_service.repository.LoanRepo;
import microbank.loan_analytics_service.repository.OutboxEventRepo;
import microbank.loan_analytics_service.service.LoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LoanServiceApplicationTests {

    @Mock private LoanRepo loanRepo;
    @Mock private OutboxEventRepo outboxRepo;
    @Mock private LoanAccountClient accountClient;

    private LoanService loanService;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        loanService = new LoanService(loanRepo, outboxRepo, accountClient, mapper, 4);
    }

    @Test
    void emiCalculationHandlesZeroAndPositiveInterest() {
        assertEquals(new BigDecimal("100.0000"),
                loanService.calculateMonthlyEmi(new BigDecimal("1200"), BigDecimal.ZERO, 12));
        BigDecimal emi = loanService.calculateMonthlyEmi(new BigDecimal("10000"), new BigDecimal("12"), 12);
        assertEquals(new BigDecimal("888.4879"), emi);
    }

    @Test
    void fullLoanLifecycleMovesMoneyAndQueuesOutbox() {
        when(loanRepo.save(any(LoanEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(accountClient.fetchEmail("ACC1")).thenReturn("alice@example.com");

        LoanResponse applied = loanService.applyForLoan(new LoanApplyRequest(
                "ACC1", new BigDecimal("1000"), new BigDecimal("10"), 12));
        assertEquals(LoanStatus.PENDING, applied.status());

        LoanEntity entity = LoanEntity.builder()
                .loanId(applied.loanId()).accountId("ACC1")
                .principalAmount(new BigDecimal("1000.0000"))
                .outstandingBalance(new BigDecimal("1000.0000"))
                .annualInterestRate(new BigDecimal("10.0000"))
                .tenureMonths(12).monthlyEmi(applied.monthlyEmi())
                .status(LoanStatus.PENDING).build();
        when(loanRepo.findById(applied.loanId())).thenReturn(Optional.of(entity));

        assertEquals(LoanStatus.APPROVED, loanService.approveLoan(applied.loanId()).status());
        assertEquals(LoanStatus.DISBURSED, loanService.disburseLoan(applied.loanId()).status());
        verify(accountClient).credit(eq("ACC1"), eq(new BigDecimal("1000.0000")), contains("-DISB"), any());

        assertThrows(IllegalArgumentException.class,
                () -> loanService.repayLoan(applied.loanId(), new LoanRepaymentRequest(new BigDecimal("1500"))));

        assertEquals(new BigDecimal("600.0000"),
                loanService.repayLoan(applied.loanId(), new LoanRepaymentRequest(new BigDecimal("400"))).outstandingBalance());
        LoanResponse repaid = loanService.repayLoan(applied.loanId(), new LoanRepaymentRequest(new BigDecimal("600")));
        assertEquals(LoanStatus.REPAID, repaid.status());
        verify(accountClient, times(2)).debit(eq("ACC1"), any(), contains("-REP-"), any());
        verify(outboxRepo, times(4)).save(any(OutboxEventEntity.class));
    }

    @Test
    void invalidLifecycleTransitionThrows() {
        LoanEntity pending = LoanEntity.builder().loanId("LN-1").status(LoanStatus.PENDING).build();
        when(loanRepo.findById("LN-1")).thenReturn(Optional.of(pending));
        assertThrows(IllegalStateException.class, () -> loanService.disburseLoan("LN-1"));
        assertThrows(IllegalStateException.class, () -> loanService.repayLoan("LN-1", new LoanRepaymentRequest(BigDecimal.TEN)));
    }
}
