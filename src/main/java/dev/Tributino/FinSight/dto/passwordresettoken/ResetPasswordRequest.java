package dev.Tributino.FinSight.dto.passwordresettoken;

import dev.Tributino.FinSight.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank(message = "Token is required")
        String token,

        @NotBlank(message = "New password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        @MaxUtf8Bytes(value = 72, message = "Password must not exceed 72 bytes")
        String newPassword
) {
}