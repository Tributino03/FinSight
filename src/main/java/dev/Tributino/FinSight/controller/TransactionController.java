package dev.Tributino.FinSight.controller;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import dev.Tributino.FinSight.exception.ErrorResponse;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.PageResponse;
import dev.Tributino.FinSight.dto.transaction.TransactionRequest;
import dev.Tributino.FinSight.dto.transaction.TransactionResponse;
import dev.Tributino.FinSight.dto.transaction.TransactionUpdateRequest;
import dev.Tributino.FinSight.enums.TransactionType;
import dev.Tributino.FinSight.service.IdempotencyService;
import dev.Tributino.FinSight.service.TransactionService;
import dev.Tributino.FinSight.validation.AllowedSort;
import dev.Tributino.FinSight.validation.SortScope;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    private static final String IDEMPOTENT_REPLAYED_HEADER = "Idempotent-Replayed";

    private final TransactionService transactionService;
    private final IdempotencyService idempotencyService;

    public TransactionController(
            TransactionService transactionService,
            IdempotencyService idempotencyService) {

        this.transactionService = transactionService;
        this.idempotencyService = idempotencyService;
    }

    @GetMapping
    public ResponseEntity<PageResponse<TransactionResponse>> findAllByUser(
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable) {

        return ResponseEntity.ok(transactionService.findAllByUser(loggedUser, pageable));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransactionResponse> findById(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {

        return ResponseEntity.ok(transactionService.findById(id, loggedUser));
    }

    @GetMapping("/account/{accountId}")
    public ResponseEntity<PageResponse<TransactionResponse>> findByAccountId(
            @PathVariable Long accountId,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable) {

        return ResponseEntity.ok(transactionService.findByAccountId(accountId, loggedUser, pageable));
    }

    @GetMapping("/account/{accountId}/filter")
    public ResponseEntity<PageResponse<TransactionResponse>> filterTransactionsByAccountAndDate(
            @PathVariable Long accountId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable) {

        return ResponseEntity.ok(
                transactionService.filterTransactionsByAccountAndDate(
                        accountId, startDate, endDate, loggedUser, pageable));
    }

    @GetMapping("/category/{categoryId}")
    public ResponseEntity<PageResponse<TransactionResponse>> findByCategoryId(
            @PathVariable Long categoryId,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable) {

        return ResponseEntity.ok(transactionService.findByCategoryId(categoryId, loggedUser, pageable));
    }

    @GetMapping("/type")
    public ResponseEntity<PageResponse<TransactionResponse>> findByTransactionType(
            @RequestParam TransactionType transactionType,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable) {

        return ResponseEntity.ok(
                transactionService.findByTransactionType(transactionType, loggedUser, pageable));
    }

    @Operation(summary = "Lancar debito")
    @ApiResponse(responseCode = "201", description = "Lancamento criado ou repetido", useReturnTypeSchema = true,
            headers = @Header(name = IDEMPOTENT_REPLAYED_HEADER,
                    description = "true quando a resposta veio de uma chamada anterior",
                    schema = @Schema(type = "boolean")))
    @ApiResponse(responseCode = "409", description = "Conflito de concorrencia ou de estado (ex.: conta arquivada)",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "Idempotency-Key reutilizada com outra requisicao",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/account/{accountId}/category/{categoryId}/debit")
    public ResponseEntity<TransactionResponse> createDebit(
            @Parameter(description = "Obrigatoria. Um UUID novo por lancamento; repita o mesmo valor apenas "
                    + "ao reenviar a mesma requisicao. Vale por 24 horas.",
                    schema = @Schema(minLength = 16, maxLength = 100, pattern = "^[A-Za-z0-9_-]{16,100}$"))
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransactionRequest request,
            @PathVariable Long accountId,
            @PathVariable Long categoryId,
            @AuthenticationPrincipal User loggedUser) {

        IdempotencyService.Result<TransactionResponse> result =
                idempotencyService.execute(
                        loggedUser.getId(),
                        idempotencyKey,
                        "DEBIT:" + accountId + ":" + categoryId,
                        request,
                        TransactionResponse.class,
                        () -> transactionService.createDebit(request, accountId, categoryId, loggedUser)
                );

        return toCreatedResponse(result);
    }

    @Operation(summary = "Lancar credito")
    @ApiResponse(responseCode = "201", description = "Lancamento criado ou repetido", useReturnTypeSchema = true,
            headers = @Header(name = IDEMPOTENT_REPLAYED_HEADER,
                    description = "true quando a resposta veio de uma chamada anterior",
                    schema = @Schema(type = "boolean")))
    @ApiResponse(responseCode = "409", description = "Conflito de concorrencia ou de estado (ex.: conta arquivada)",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "Idempotency-Key reutilizada com outra requisicao",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @PostMapping("/account/{accountId}/category/{categoryId}/credit")
    public ResponseEntity<TransactionResponse> createCredit(
            @Parameter(description = "Obrigatoria. Um UUID novo por lancamento; repita o mesmo valor apenas "
                    + "ao reenviar a mesma requisicao. Vale por 24 horas.",
                    schema = @Schema(minLength = 16, maxLength = 100, pattern = "^[A-Za-z0-9_-]{16,100}$"))
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody TransactionRequest request,
            @PathVariable Long accountId,
            @PathVariable Long categoryId,
            @AuthenticationPrincipal User loggedUser) {

        IdempotencyService.Result<TransactionResponse> result =
                idempotencyService.execute(
                        loggedUser.getId(),
                        idempotencyKey,
                        "CREDIT:" + accountId + ":" + categoryId,
                        request,
                        TransactionResponse.class,
                        () -> transactionService.createCredit(request, accountId, categoryId, loggedUser)
                );

        return toCreatedResponse(result);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<TransactionResponse> updateDescription(
            @PathVariable Long id,
            @Valid @RequestBody TransactionUpdateRequest transactionUpdateRequest,
            @AuthenticationPrincipal User loggedUser) {

        TransactionResponse updatedTransaction =
                transactionService.updateDescription(id, transactionUpdateRequest.newDescription(), loggedUser);
        return ResponseEntity.ok(updatedTransaction);
    }

    @PatchMapping("/{id}/cancel")
    public ResponseEntity<TransactionResponse> cancelTransaction(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {

        TransactionResponse cancelledTransaction =
                transactionService.cancelTransaction(id, loggedUser);
        return ResponseEntity.ok(cancelledTransaction);
    }

    private ResponseEntity<TransactionResponse> toCreatedResponse(
            IdempotencyService.Result<TransactionResponse> result) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .header(IDEMPOTENT_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.body());
    }
}