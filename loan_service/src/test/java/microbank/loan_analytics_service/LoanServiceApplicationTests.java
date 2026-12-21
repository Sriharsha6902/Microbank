package microbank.loan_analytics_service;

import microbank.common.kafka.KafkaTopics;
import microbank.loan_analytics_service.dto.LoanApplyRequest;
import microbank.loan_analytics_service.dto.LoanRepaymentRequest;
import microbank.loan_analytics_service.dto.LoanResponse;
import microbank.loan_analytics_service.entity.LoanEntity;
import microbank.loan_analytics_service.enums.LoanStatus;
import microbank.loan_analytics_service.repository.LoanRepo;
import microbank.loan_analytics_service.service.LoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LoanServiceApplicationTests {

    @Mock
    private LoanRepo loanRepo;
    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    private LoanService loanService;

    @BeforeEach
    void setUp() {
        loanService = new LoanService(loanRepo, kafkaTemplate, 4);
    }

    @Test
    void emiCalculationHandlesZeroAndPositiveInterest() {
        assertEquals(new BigDecimal("100.0000"),
                loanService.calculateMonthlyEmi(new BigDecimal("1200"), BigDecimal.ZERO, 12));
        BigDecimal emi = loanService.calculateMonthlyEmi(new BigDecimal("10000"), new BigDecimal("12"), 12);
        assertEquals(new BigDecimal("888.4879"), emi);
    }

    @Test
    void fullLoanLifecycleTransitionsProperly() {
        when(loanRepo.save(any(LoanEntity.class))).thenAnswer(inv -> inv.getArgument(0));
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
        assertEquals(new BigDecimal("600.0000"),
                loanService.repayLoan(applied.loanId(), new LoanRepaymentRequest(new BigDecimal("400"))).outstandingBalance());

        LoanResponse repaid = loanService.repayLoan(applied.loanId(), new LoanRepaymentRequest(new BigDecimal("600")));
        assertEquals(LoanStatus.REPAID, repaid.status());
        assertEquals(new BigDecimal("0.0000"), repaid.outstandingBalance());
        verify(kafkaTemplate, atLeast(3)).send(eq(KafkaTopics.LOAN_EVENTS), eq(applied.loanId()), any());
    }

    @Test
    void invalidLifecycleTransitionThrows() {
        LoanEntity pending = LoanEntity.builder().loanId("LN-1").status(LoanStatus.PENDING).build();
        when(loanRepo.findById("LN-1")).thenReturn(Optional.of(pending));
        assertThrows(IllegalStateException.class, () -> loanService.disburseLoan("LN-1"));
        assertThrows(IllegalStateException.class, () -> loanService.repayLoan("LN-1", new LoanRepaymentRequest(BigDecimal.TEN)));
    }
}
