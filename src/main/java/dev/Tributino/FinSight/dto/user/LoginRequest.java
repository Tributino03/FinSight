package dev.Tributino.FinSight.dto.user;

import dev.Tributino.FinSight.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(

        @NotBlank(message = "Email is required")
        @Email(message = "Invalid email")
        @Size(max = 150, message = "Email must not exceed 150 characters")
        String email,

        @NotBlank(message = "Password is required")
        @Size(max = 72, message = "Invalid credentials")
        @MaxUtf8Bytes(value = 72, message = "Invalid credentials")
        String password
) {
}