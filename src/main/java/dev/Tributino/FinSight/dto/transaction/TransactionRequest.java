package dev.Tributino.FinSight.dto.transaction;

import io.swagger.v3.oas.annotations.media.Schema;
import dev.Tributino.FinSight.enums.PaymentMethod;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TransactionRequest(

        @Schema(example = "25.90")
        @NotNull(message = "Amount is required")
        @Positive(message = "Amount must be greater than zero")
        @Digits(
                integer = 17,
                fraction = 2,
                message = "Amount must have at most 17 integer digits and 2 decimal places"
        )
        BigDecimal amount,

        @Schema(example = "Compra no mercado")
        @NotBlank(message = "Description is required")
        @Size(min = 5, max = 255, message = "Description must be between 5 and 255 characters")
        String description,

        @Schema(type = "string", example = "2026-01-15T14:30:00",
                description = "Horario local de Sao Paulo, sem fuso; nao pode estar no futuro")
        @NotNull(message = "Transaction date is required")
        LocalDateTime transactionDate,

        @NotNull(message = "Payment method is required")
        PaymentMethod paymentMethod

) {
}