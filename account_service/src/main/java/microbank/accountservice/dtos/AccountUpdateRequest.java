package microbank.accountservice.dtos;

import jakarta.validation.constraints.Email;

public record AccountUpdateRequest(
        String firstName,
        String lastName,
        String contactNo,
        String alternateContactNo,
        @Email(message = "email must be valid") String email
) {
}
