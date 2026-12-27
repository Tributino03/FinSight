package dev.Tributino.FinSight.dto.user;

import dev.Tributino.FinSight.validation.MaxUtf8Bytes;
import dev.Tributino.FinSight.validation.NoUrl;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(

        @Size(min = 2, max = 100, message = "Name must be between 2 and 100 characters")
        @NoUrl String name,

        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        @MaxUtf8Bytes(value = 72, message = "Password must not exceed 72 bytes")
        String password,

        @Size(max = 72, message = "Current password is too long")
        @MaxUtf8Bytes(value = 72, message = "Current password is too long")
        String currentPassword

) {
    public boolean changesPassword() {
        return password != null && !password.isBlank();
    }

    public boolean changesName() {
        return name != null && !name.isBlank();
    }
}