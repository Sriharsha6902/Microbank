package microbank.accountservice.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import microbank.accountservice.dtos.AccountCreateRequest;
import microbank.accountservice.dtos.AccountResponse;
import microbank.accountservice.dtos.AccountUpdateRequest;
import microbank.accountservice.dtos.BalanceUpdateRequest;
import microbank.accountservice.dtos.TransferRequest;
import microbank.accountservice.dtos.TransferResponse;
import microbank.accountservice.service.AccountServ;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RequiredArgsConstructor
@RestController
@RequestMapping("/account")
public class AccountController {
    private final AccountServ service;

    @PostMapping(value = {"", "/create"}, produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> createAccount(@Valid @RequestBody AccountCreateRequest request,
                                                         Authentication auth) {
        if (!isPrivileged(auth) && !auth.getName().equals(request.username())) {
            throw new AccessDeniedException("Cannot create an account for another user");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createAccount(request));
    }

    @PutMapping(value = "/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> updateAccount(@PathVariable String accountId,
                                                         @Valid @RequestBody AccountUpdateRequest request,
                                                         Authentication auth) {
        enforceOwnership(accountId, auth);
        return ResponseEntity.ok(service.updateAccount(accountId, request));
    }

    @DeleteMapping(value = "/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> deleteAccount(@PathVariable String accountId, Authentication auth) {
        enforceOwnership(accountId, auth);
        return ResponseEntity.ok(service.deleteAccount(accountId));
    }

    @GetMapping(value = "/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> getAccount(@PathVariable String accountId, Authentication auth) {
        enforceOwnership(accountId, auth);
        return ResponseEntity.ok(service.getAccount(accountId));
    }

    @PostMapping(value = "/{accountId}/debit", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> debitAccount(@PathVariable String accountId,
                                                        @Valid @RequestBody BalanceUpdateRequest request,
                                                        Authentication auth) {
        enforceOwnership(accountId, auth);
        return ResponseEntity.ok(service.debitAccount(accountId, request));
    }

    @PostMapping(value = "/{accountId}/credit", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> creditAccount(@PathVariable String accountId,
                                                         @Valid @RequestBody BalanceUpdateRequest request,
                                                         Authentication auth) {
        if (!isPrivileged(auth) && !service.isOwnedBy(accountId, auth.getName())) {
            throw new AccessDeniedException("Not authorized to credit this account");
        }
        return ResponseEntity.ok(service.creditAccount(accountId, request));
    }

    @PostMapping(value = "/transfer", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransferResponse> transfer(@Valid @RequestBody TransferRequest request,
                                                     Authentication auth) {
        enforceOwnership(request.fromAccountId(), auth);
        return ResponseEntity.ok(service.transfer(request));
    }

    private void enforceOwnership(String accountId, Authentication auth) {
        if (!isPrivileged(auth) && !service.isOwnedBy(accountId, auth.getName())) {
            throw new AccessDeniedException("Not authorized to access account " + accountId);
        }
    }

    private boolean isPrivileged(Authentication auth) {
        if (auth == null) return false;
        return auth.getAuthorities().stream().anyMatch(a ->
                "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_INTERNAL_SERVICE".equals(a.getAuthority()));
    }
}
