package microbank.ledger_service.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import microbank.ledger_service.data.dtos.LedgerReqDto;
import microbank.ledger_service.data.dtos.LedgerResDto;
import microbank.ledger_service.service.LedgerService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/ledger")
@RequiredArgsConstructor
public class LedgerController {
    private final LedgerService ledgerService;

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LedgerResDto> recordEntry(@Valid @RequestBody LedgerReqDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ledgerService.recordEntry(request));
    }

    @GetMapping(value = "/account/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<LedgerResDto>> getByAccount(
            @PathVariable String accountId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return ResponseEntity.ok(ledgerService.getEntriesForAccountPaged(accountId, PageRequest.of(Math.max(page, 0), safeSize)));
    }

    @GetMapping(value = "/transaction/{transactionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<LedgerResDto>> getByTransaction(@PathVariable String transactionId) {
        return ResponseEntity.ok(ledgerService.getEntriesForTransaction(transactionId));
    }
}
