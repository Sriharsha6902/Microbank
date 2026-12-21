package microbank.transaction_service.controller;

import lombok.RequiredArgsConstructor;
import microbank.transaction_service.dto.TransactionReqDto;
import microbank.transaction_service.dto.TransactionResDto;
import microbank.transaction_service.entity.TransactionEntity;
import microbank.transaction_service.service.TransactionService;
import microbank.transaction_service.util.TransactionUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RequestMapping("/transaction")
@RequiredArgsConstructor
@RestController
public class TransactionController {
    private final TransactionUtils transactionUtils;
    private final TransactionService transactionService;

    @PostMapping(value = "/create", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransactionResDto> createTransaction(
            @RequestParam(required = false) String idempotencyKey,
            @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            @RequestBody TransactionReqDto transactionReqDto) {
        TransactionEntity entity = toEntity(transactionReqDto, idempotencyKey, headerKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(transactionService.createTransaction(entity));
    }

    @PostMapping(value = "/transfer", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransactionResDto> transferAmount(
            @RequestParam(required = false) String idempotencyKey,
            @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            @RequestBody TransactionReqDto transactionReqDto) {
        TransactionEntity entity = toEntity(transactionReqDto, idempotencyKey, headerKey);
        return ResponseEntity.ok(transactionService.transferAmount(entity));
    }

    @PostMapping(value = "/withdraw", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransactionResDto> withdrawAmount(
            @RequestParam(required = false) String idempotencyKey,
            @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            @RequestBody TransactionReqDto transactionReqDto) {
        TransactionEntity entity = toEntity(transactionReqDto, idempotencyKey, headerKey);
        return ResponseEntity.ok(transactionService.withdrawAmount(entity));
    }

    @PostMapping(value = "/deposit", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransactionResDto> depositAmount(
            @RequestParam(required = false) String idempotencyKey,
            @RequestHeader(value = "Idempotency-Key", required = false) String headerKey,
            @RequestBody TransactionReqDto transactionReqDto) {
        TransactionEntity entity = toEntity(transactionReqDto, idempotencyKey, headerKey);
        return ResponseEntity.ok(transactionService.depositAmount(entity));
    }

    @GetMapping(value = "/{transactionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TransactionResDto> getTransaction(@PathVariable String transactionId) {
        return ResponseEntity.ok(transactionService.getTransaction(transactionId));
    }

    @GetMapping(value = "/account/{accountId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<TransactionResDto>> getAccountTransactions(@PathVariable String accountId) {
        return ResponseEntity.ok(transactionService.getByAccount(accountId));
    }

    private TransactionEntity toEntity(TransactionReqDto dto, String queryKey, String headerKey) {
        TransactionEntity entity = transactionUtils.mapFromDto(dto);
        String resolvedKey = headerKey != null && !headerKey.isBlank() ? headerKey
                : (queryKey != null && !queryKey.isBlank() ? queryKey : dto.getIdempotencyKey());
        entity.setIdempotencyKey(resolvedKey);
        return entity;
    }
}
