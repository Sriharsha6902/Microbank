package microbank.transaction_service.util;

import microbank.common.util.MoneyUtils;
import microbank.common.util.SnowFlakeGen;
import microbank.transaction_service.dto.TransactionReqDto;
import microbank.transaction_service.dto.TransactionResDto;
import microbank.transaction_service.entity.TransactionEntity;
import microbank.transaction_service.enums.TransactionStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class TransactionUtils {
    private final SnowFlakeGen snowFlakeGen;

    public TransactionUtils(@Value("${snowflake.node-id:-1}") long nodeId) {
        long resolved = SnowFlakeGen.resolveNodeId(nodeId, System.getenv("HOSTNAME"));
        this.snowFlakeGen = new SnowFlakeGen(resolved);
    }

    public String generateTransactionId() {
        return "TXN-" + snowFlakeGen.createEntityId();
    }

    public String generateTransactionCode() {
        return "REF-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    }

    public TransactionEntity mapFromDto(TransactionReqDto dto) {
        return TransactionEntity.builder()
                .transactionId(generateTransactionId())
                .transactionCode(generateTransactionCode())
                .amount(MoneyUtils.requirePositive(dto.getAmount()))
                .createdAt(Instant.now())
                .status(TransactionStatus.PENDING)
                .transactionType(dto.getTransactionType())
                .description(dto.getDescription())
                .toAccountId(dto.getToAccountId())
                .fromAccountId(dto.getFromAccountId())
                .idempotencyKey(dto.getIdempotencyKey())
                .build();
    }

    public TransactionResDto mapFromEntity(TransactionEntity entity) {
        return TransactionResDto.builder()
                .transactionReference(entity.getTransactionCode())
                .status(entity.getStatus())
                .amount(entity.getAmount())
                .createdAt(entity.getCreatedAt())
                .transactionType(entity.getTransactionType())
                .processedAt(entity.getProcessedAt())
                .failureReason(entity.getFailureReason())
                .fromAccountId(entity.getFromAccountId())
                .toAccountId(entity.getToAccountId())
                .build();
    }
}
