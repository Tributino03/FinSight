package dev.Tributino.FinSight.controller;

import dev.Tributino.FinSight.domain.User;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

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
    public ResponseEntity<List<TransactionResponse>> findAllByUser(
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable)
    {

        return ResponseEntity.ok(
                transactionService.findAllByUser(loggedUser, pageable)
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<TransactionResponse> findById(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {

        return ResponseEntity.ok(
                transactionService.findById(id, loggedUser)
        );
    }

    @GetMapping("/account/{accountId}")
    public ResponseEntity<List<TransactionResponse>> findByAccountId(
            @PathVariable Long accountId,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable)
    {

        return ResponseEntity.ok(
                transactionService.findByAccountId(accountId, loggedUser, pageable)
        );
    }

    @GetMapping("/account/{accountId}/filter")
    public ResponseEntity<List<TransactionResponse>> filterTransactionsByAccountAndDate(
            @PathVariable Long accountId,
            @RequestParam LocalDateTime startDate,
            @RequestParam LocalDateTime endDate,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable)
    {

        return ResponseEntity.ok(
                transactionService.filterTransactionsByAccountAndDate(
                        accountId,
                        startDate,
                        endDate,
                        loggedUser,
                        pageable
                )
        );
    }

    @GetMapping("/category/{categoryId}")
    public ResponseEntity<List<TransactionResponse>> findByCategoryId(
            @PathVariable Long categoryId,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable)
    {

        return ResponseEntity.ok(
                transactionService.findByCategoryId(categoryId, loggedUser, pageable)
        );
    }

    @GetMapping("/type")
    public ResponseEntity<List<TransactionResponse>> findByTransactionType(
            @RequestParam TransactionType transactionType,
            @AuthenticationPrincipal User loggedUser,
            @AllowedSort(SortScope.TRANSACTION)
            @PageableDefault(size = 10, sort = "id") Pageable pageable)
    {

        return ResponseEntity.ok(
                transactionService.findByTransactionType(
                        transactionType,
                        loggedUser,
                        pageable
                )
        );
    }

    @PostMapping("/account/{accountId}/category/{categoryId}/debit")
    public ResponseEntity<TransactionResponse> createDebit(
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
                        () -> transactionService.createDebit(
                                request,
                                accountId,
                                categoryId,
                                loggedUser
                        )
                );

        return toCreatedResponse(result);
    }

    @PostMapping("/account/{accountId}/category/{categoryId}/credit")
    public ResponseEntity<TransactionResponse> createCredit(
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
                        () -> transactionService.createCredit(
                                request,
                                accountId,
                                categoryId,
                                loggedUser
                        )
                );

        return toCreatedResponse(result);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<TransactionResponse> updateDescription(
            @PathVariable Long id,
            @Valid @RequestBody TransactionUpdateRequest transactionUpdateRequest,
            @AuthenticationPrincipal User loggedUser) {

        TransactionResponse updatedTransaction =
                transactionService.updateDescription(
                        id,
                        transactionUpdateRequest.newDescription(),
                        loggedUser
                );

        return ResponseEntity.ok(updatedTransaction);
    }

    @PatchMapping("/{id}/cancel")
    public ResponseEntity<TransactionResponse> cancelTransaction(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {

        TransactionResponse cancelledTransaction =
                transactionService.cancelTransaction(
                        id,
                        loggedUser
                );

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
