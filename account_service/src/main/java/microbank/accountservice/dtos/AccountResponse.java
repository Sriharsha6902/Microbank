package microbank.accountservice.dtos;

import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record AccountResponse(
        String accountId,
        String username,
        String firstName,
        String lastName,
        String contactNo,
        String alternateContactNo,
        String email,
        BigDecimal balance,
        String message,
        boolean success
) {
}
