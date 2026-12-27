package dev.Tributino.FinSight.dto.account;

import java.math.BigDecimal;
import java.time.LocalDate;

public record AccountBalanceResponse(Long accountId, LocalDate date, BigDecimal balance) {
}