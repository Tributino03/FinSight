package dev.Tributino.FinSight.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import dev.Tributino.FinSight.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(

        @Schema(example = "maria@example.com")
        @NotBlank(message = "Email is required")
        @Email(message = "Invalid email")
        @Size(max = 150, message = "Email must not exceed 150 characters")
        String email,

        @Schema(example = "SenhaForte123")
        @NotBlank(message = "Password is required")
        @Size(max = 72, message = "Invalid credentials")
        @MaxUtf8Bytes(value = 72, message = "Invalid credentials")
        String password
) {
}