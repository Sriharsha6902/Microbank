package microbank.loan_analytics_service.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import microbank.loan_analytics_service.dto.LoanApplyRequest;
import microbank.loan_analytics_service.dto.LoanRepaymentRequest;
import microbank.loan_analytics_service.dto.LoanResponse;
import microbank.loan_analytics_service.service.LoanService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/loan")
@RequiredArgsConstructor
public class LoanController {
    private final LoanService loanService;

    @PostMapping(value = "/apply", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoanResponse> apply(@Valid @RequestBody LoanApplyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(loanService.applyForLoan(request));
    }

    @PostMapping(value = "/{loanId}/approve", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoanResponse> approve(@PathVariable String loanId) {
        return ResponseEntity.ok(loanService.approveLoan(loanId));
    }

    @PostMapping(value = "/{loanId}/disburse", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoanResponse> disburse(@PathVariable String loanId) {
        return ResponseEntity.ok(loanService.disburseLoan(loanId));
    }

    @PostMapping(value = "/{loanId}/repay", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoanResponse> repay(@PathVariable String loanId,
                                              @Valid @RequestBody LoanRepaymentRequest request) {
        return ResponseEntity.ok(loanService.repayLoan(loanId, request));
    }

    @GetMapping(value = "/{loanId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoanResponse> getLoan(@PathVariable String loanId) {
        return ResponseEntity.ok(loanService.getLoan(loanId));
    }

    @GetMapping(value = "/account/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<LoanResponse>> getByAccount(
            @PathVariable String accountId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return ResponseEntity.ok(loanService.getLoansByAccountPaged(accountId, PageRequest.of(Math.max(page, 0), safeSize)));
    }
}
