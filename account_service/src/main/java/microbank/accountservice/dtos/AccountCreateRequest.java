package microbank.accountservice.dtos;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;

public record AccountCreateRequest(
        @NotBlank(message = "username is required") String username,
        @NotBlank(message = "firstName is required") String firstName,
        @NotBlank(message = "lastName is required") String lastName,
        @NotBlank(message = "contactNo is required") String contactNo,
        String alternateContactNo,
        @NotBlank(message = "email is required") @Email(message = "email must be valid") String email,
        @DecimalMin(value = "0.00", message = "initialBalance cannot be negative") BigDecimal initialBalance
) {
}
