package dev.Tributino.FinSight.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import dev.Tributino.FinSight.validation.MaxUtf8Bytes;
import dev.Tributino.FinSight.validation.NoUrl;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(

        @Schema(example = "Maria Silva")
        @NotBlank(message = "Name is required")
        @Size(min = 2, max = 100, message = "Name must be between 2 and 100 characters")
        @NoUrl String name ,

        @Schema(example = "maria@example.com")
        @NotBlank(message = "Email is required")
        @Email(message = "Invalid email")
        @Size(max = 150, message = "Email must not exceed 150 characters")
        String email,

        @Schema(example = "SenhaForte123")
        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        @MaxUtf8Bytes(value = 72, message = "Password must not exceed 72 bytes")
        String password
) {
}