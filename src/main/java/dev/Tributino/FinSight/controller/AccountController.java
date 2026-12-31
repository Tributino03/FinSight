package dev.Tributino.FinSight.controller;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.account.AccountBalanceResponse;
import dev.Tributino.FinSight.dto.account.AccountRequest;
import dev.Tributino.FinSight.dto.account.AccountResponse;
import dev.Tributino.FinSight.dto.account.AccountUpdateRequest;
import dev.Tributino.FinSight.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<AccountResponse> findById(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) throws AccessDeniedException {

        AccountResponse response = accountService.findById(id, loggedUser);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}/balance")
    public ResponseEntity<AccountBalanceResponse> balanceAt(
            @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal User loggedUser) {

        return ResponseEntity.ok(accountService.balanceAt(id, date, loggedUser));
    }

    @GetMapping
    public ResponseEntity<List<AccountResponse>> findByUserId(
            @AuthenticationPrincipal User loggedUser) {

        return ResponseEntity.ok(accountService.findByUserId(loggedUser.getId(), loggedUser));
    }

    @ApiResponse(responseCode = "201", description = "Conta criada", useReturnTypeSchema = true)
    @PostMapping
    public ResponseEntity<AccountResponse> create(
            @Valid @RequestBody AccountRequest request,
            @AuthenticationPrincipal User loggedUser) {

        AccountResponse createdAccount = accountService.create(request, loggedUser.getId(), loggedUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(createdAccount);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<AccountResponse> updateName(
            @PathVariable Long id,
            @Valid @RequestBody AccountUpdateRequest accountUpdateRequest,
            @AuthenticationPrincipal User loggedUser) {
        AccountResponse updatedAccount = accountService.updateName(id, accountUpdateRequest.newName(), loggedUser);
        return ResponseEntity.ok(updatedAccount);
    }

    @ApiResponse(responseCode = "204", description = "Conta arquivada; o historico e preservado")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable Long id,
            @AuthenticationPrincipal User loggedUser) {
        accountService.delete(id, loggedUser);
        return ResponseEntity.noContent().build();
    }
}