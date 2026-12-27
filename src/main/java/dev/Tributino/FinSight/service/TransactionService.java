package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.config.ClockConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.PageResponse;
import dev.Tributino.FinSight.dto.transaction.TransactionRequest;
import dev.Tributino.FinSight.dto.transaction.TransactionResponse;
import dev.Tributino.FinSight.enums.TransactionStatus;
import dev.Tributino.FinSight.enums.TransactionType;
import dev.Tributino.FinSight.mapper.TransactionMapper;
import dev.Tributino.FinSight.repository.TransactionRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

@Service
public class TransactionService {

    private static final String NOT_FOUND = "Transaction not found";
    private static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(5);

    private final TransactionRepository transactionRepository;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final TransactionMapper transactionMapper;
    private final Clock clock;

    public TransactionService(
            TransactionRepository transactionRepository,
            AccountService accountService,
            CategoryService categoryService,
            TransactionMapper transactionMapper,
            Clock clock) {

        this.transactionRepository = transactionRepository;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.transactionMapper = transactionMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findAllByUser(User loggedUser, Pageable pageable) {
        return PageResponse.of(
                transactionRepository.findAllByUser(loggedUser, pageable),
                transactionMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public TransactionResponse findById(Long id, User loggedUser) {
        Transaction transaction = findEntityByIdAndUser(id, loggedUser);
        return transactionMapper.toResponse(transaction);
    }

    private Transaction findEntityByIdAndUser(Long id, User loggedUser) {
        return transactionRepository.findById(id)
                .filter(t -> t.getAccount().getUser().getId().equals(loggedUser.getId()))
                .orElseThrow(() -> new EntityNotFoundException(NOT_FOUND));
    }

    private Transaction findEntityByIdAndUserForUpdate(Long id, User loggedUser) {
        return transactionRepository.findByIdForUpdate(id)
                .filter(t -> t.getAccount().getUser().getId().equals(loggedUser.getId()))
                .orElseThrow(() -> new EntityNotFoundException(NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findByAccountId(Long accountId, User loggedUser, Pageable pageable) {
        accountService.findEntityByIdAndUser(accountId, loggedUser);
        return PageResponse.of(
                transactionRepository.findByAccountId(accountId, pageable),
                transactionMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> filterTransactionsByAccountAndDate(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            User loggedUser,
            Pageable pageable) {

        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("Start date and end date are required.");
        }

        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("Start date cannot be after end date.");
        }

        accountService.findEntityByIdAndUser(accountId, loggedUser);

        return PageResponse.of(
                transactionRepository.findByAccountIdAndTransactionDateBetween(accountId, startDate, endDate, pageable),
                transactionMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findByCategoryId(
            Long categoryId,
            User loggedUser,
            Pageable pageable) {

        categoryService.findEntityByIdAndUser(categoryId, loggedUser);
        return PageResponse.of(
                transactionRepository.findByCategoryIdAndAccount_UserId(categoryId, loggedUser.getId(), pageable),
                transactionMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> findByTransactionType(
            TransactionType transactionType,
            User loggedUser,
            Pageable pageable) {

        return PageResponse.of(
                transactionRepository.findByTransactionTypeAndAccount_UserId(transactionType, loggedUser.getId(), pageable),
                transactionMapper::toResponse);
    }

    @Transactional
    public TransactionResponse createDebit(
            TransactionRequest request,
            Long accountId,
            Long categoryId,
            User loggedUser) {

        ensureNotInFuture(request.transactionDate());

        Account account = accountService.findEntityByIdAndUserForUpdate(accountId, loggedUser);
        Category category = categoryService.findEntityByIdAndUser(categoryId, loggedUser);

        Transaction newTransaction = new Transaction(
                request.amount(),
                request.description(),
                TransactionType.DEBIT,
                request.paymentMethod(),
                TransactionStatus.COMPLETED,
                request.transactionDate(),
                account,
                category
        );

        account.debit(request.amount());

        Transaction savedTransaction = transactionRepository.save(newTransaction);
        return transactionMapper.toResponse(savedTransaction);
    }

    @Transactional
    public TransactionResponse createCredit(
            TransactionRequest request,
            Long accountId,
            Long categoryId,
            User loggedUser) {

        ensureNotInFuture(request.transactionDate());

        Account account = accountService.findEntityByIdAndUserForUpdate(accountId, loggedUser);
        Category category = categoryService.findEntityByIdAndUser(categoryId, loggedUser);

        Transaction newTransaction = new Transaction(
                request.amount(),
                request.description(),
                TransactionType.CREDIT,
                request.paymentMethod(),
                TransactionStatus.COMPLETED,
                request.transactionDate(),
                account,
                category
        );

        account.credit(request.amount());

        Transaction savedTransaction = transactionRepository.save(newTransaction);
        return transactionMapper.toResponse(savedTransaction);
    }

    @Transactional
    public TransactionResponse updateDescription(
            Long transactionId,
            String newDescription,
            User loggedUser) {

        Transaction existingTransaction = findEntityByIdAndUserForUpdate(transactionId, loggedUser);
        existingTransaction.updateDescription(newDescription);
        return transactionMapper.toResponse(existingTransaction);
    }

    @Transactional
    public TransactionResponse cancelTransaction(
            Long transactionId,
            User loggedUser) {

        Long accountId = transactionRepository.findAccountIdByIdAndUserId(transactionId, loggedUser.getId())
                .orElseThrow(() -> new EntityNotFoundException(NOT_FOUND));

        Account account = accountService.findEntityByIdAndUserForUpdate(accountId, loggedUser);
        Transaction transaction = findEntityByIdAndUserForUpdate(transactionId, loggedUser);

        if (transaction.getTransactionStatus() == TransactionStatus.CANCELLED) {
            return transactionMapper.toResponse(transaction);
        }

        transaction.cancel(Instant.now(clock));

        if (transaction.getTransactionType() == TransactionType.DEBIT) {
            account.credit(transaction.getAmount());
        } else {
            account.debit(transaction.getAmount());
        }

        Transaction cancelledTransaction = transactionRepository.save(transaction);
        return transactionMapper.toResponse(cancelledTransaction);
    }

    private void ensureNotInFuture(LocalDateTime transactionDate) {
        LocalDateTime limit = LocalDateTime.now(clock.withZone(ClockConfig.BUSINESS_ZONE))
                .plus(FUTURE_TOLERANCE);

        if (transactionDate.isAfter(limit)) {
            throw new IllegalArgumentException("The transaction date cannot be in the future.");
        }
    }
}