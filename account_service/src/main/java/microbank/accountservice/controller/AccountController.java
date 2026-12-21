package microbank.accountservice.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import microbank.accountservice.dtos.AccountCreateRequest;
import microbank.accountservice.dtos.AccountResponse;
import microbank.accountservice.dtos.AccountUpdateRequest;
import microbank.accountservice.dtos.BalanceUpdateRequest;
import microbank.accountservice.service.AccountServ;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RequiredArgsConstructor
@RestController
@RequestMapping("/account")
public class AccountController {
    private final AccountServ service;

    @PostMapping(value = {"", "/create"}, produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> createAccount(@Valid @RequestBody AccountCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createAccount(request));
    }

    @PutMapping(value = "/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> updateAccount(@PathVariable String accountId,
                                                         @Valid @RequestBody AccountUpdateRequest request) {
        return ResponseEntity.ok(service.updateAccount(accountId, request));
    }

    @DeleteMapping(value = "/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> deleteAccount(@PathVariable String accountId) {
        return ResponseEntity.ok(service.deleteAccount(accountId));
    }

    @GetMapping(value = "/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> getAccount(@PathVariable String accountId) {
        return ResponseEntity.ok(service.getAccount(accountId));
    }

    @PostMapping(value = "/{accountId}/debit", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> debitAccount(@PathVariable String accountId,
                                                        @Valid @RequestBody BalanceUpdateRequest request) {
        return ResponseEntity.ok(service.debitAccount(accountId, request));
    }

    @PostMapping(value = "/{accountId}/credit", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> creditAccount(@PathVariable String accountId,
                                                         @Valid @RequestBody BalanceUpdateRequest request) {
        return ResponseEntity.ok(service.creditAccount(accountId, request));
    }
}
