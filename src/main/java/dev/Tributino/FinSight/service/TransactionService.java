package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.transaction.TransactionRequest;
import dev.Tributino.FinSight.dto.transaction.TransactionResponse;
import dev.Tributino.FinSight.enums.TransactionStatus;
import dev.Tributino.FinSight.enums.TransactionType;
import dev.Tributino.FinSight.mapper.TransactionMapper;
import dev.Tributino.FinSight.repository.TransactionRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class TransactionService {

    private final TransactionRepository transactionRepository;
    private final AccountService accountService;
    private final CategoryService categoryService;
    private final TransactionMapper transactionMapper;

    public TransactionService(
            TransactionRepository transactionRepository,
            AccountService accountService,
            CategoryService categoryService,
            TransactionMapper transactionMapper) {

        this.transactionRepository = transactionRepository;
        this.accountService = accountService;
        this.categoryService = categoryService;
        this.transactionMapper = transactionMapper;
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> findAllByUser(User loggedUser, Pageable pageable) {
        return transactionRepository.findAllByUser(loggedUser, pageable)
                .stream()
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public TransactionResponse findById(Long id, User loggedUser) {
        Transaction transaction = findEntityByIdAndUser(id, loggedUser);
        return transactionMapper.toResponse(transaction);
    }

    private Transaction findEntityByIdAndUser(Long id, User loggedUser) {
        Transaction transaction = transactionRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Transaction not found"));

        if (!transaction.getAccount().getUser().getId().equals(loggedUser.getId())) {
            throw new AccessDeniedException(
                    "Access denied: This transaction belongs to another user."
            );
        }

        return transaction;
    }

    private Transaction findEntityByIdAndUserForUpdate(Long id, User loggedUser) {
        Transaction transaction = transactionRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Transaction not found"));

        if (!transaction.getAccount().getUser().getId().equals(loggedUser.getId())) {
            throw new AccessDeniedException(
                    "Access denied: This transaction belongs to another user."
            );
        }

        return transaction;
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> findByAccountId(Long accountId, User loggedUser, Pageable pageable) {
        accountService.findEntityByIdAndUser(accountId, loggedUser);

        return transactionRepository
                .findByAccountId(accountId, pageable)
                .stream()
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> filterTransactionsByAccountAndDate(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            User loggedUser,
            Pageable pageable) {

        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException(
                    "Start date and end date are required."
            );
        }

        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException(
                    "Start date cannot be after end date."
            );
        }

        accountService.findEntityByIdAndUser(accountId, loggedUser);

        return transactionRepository
                .findByAccountIdAndTransactionDateBetween(
                        accountId,
                        startDate,
                        endDate,
                        pageable
                )
                .stream()
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> findByCategoryId(
            Long categoryId,
            User loggedUser,
            Pageable pageable) {

        categoryService.findEntityByIdAndUser(categoryId, loggedUser);

        return transactionRepository
                .findByCategoryIdAndAccount_UserId(categoryId, loggedUser.getId(), pageable)
                .stream()
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TransactionResponse> findByTransactionType(
            TransactionType transactionType,
            User loggedUser,
            Pageable pageable) {

        return transactionRepository
                .findByTransactionTypeAndAccount_UserId(
                        transactionType,
                        loggedUser.getId(),
                        pageable
                )
                .stream()
                .map(transactionMapper::toResponse)
                .toList();
    }

    @Transactional
    public TransactionResponse createDebit(
            TransactionRequest request,
            Long accountId,
            Long categoryId,
            User loggedUser) {

        Account account =
                accountService.findEntityByIdAndUserForUpdate(
                        accountId,
                        loggedUser
                );

        Category category =
                categoryService.findEntityByIdAndUser(
                        categoryId,
                        loggedUser
                );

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

        Transaction savedTransaction =
                transactionRepository.save(newTransaction);

        return transactionMapper.toResponse(savedTransaction);
    }

    @Transactional
    public TransactionResponse createCredit(
            TransactionRequest request,
            Long accountId,
            Long categoryId,
            User loggedUser) {

        Account account =
                accountService.findEntityByIdAndUserForUpdate(
                        accountId,
                        loggedUser
                );

        Category category =
                categoryService.findEntityByIdAndUser(
                        categoryId,
                        loggedUser
                );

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

        Transaction savedTransaction =
                transactionRepository.save(newTransaction);

        return transactionMapper.toResponse(savedTransaction);
    }

    @Transactional
    public TransactionResponse updateDescription(
            Long transactionId,
            String newDescription,
            User loggedUser) {

        Transaction existingTransaction =
                findEntityByIdAndUserForUpdate(transactionId, loggedUser);

        existingTransaction.updateDescription(newDescription);

        return transactionMapper.toResponse(existingTransaction);
    }

    @Transactional
    public TransactionResponse cancelTransaction(
            Long transactionId,
            User loggedUser) {

        Long accountId = transactionRepository.findAccountIdById(transactionId)
                .orElseThrow(() -> new EntityNotFoundException("Transaction not found"));

        Account account = accountService.findEntityByIdAndUserForUpdate(accountId, loggedUser);

        Transaction transaction = findEntityByIdAndUserForUpdate(transactionId, loggedUser);

        if (transaction.getTransactionStatus() == TransactionStatus.CANCELLED) {
            return transactionMapper.toResponse(transaction);
        }

        transaction.cancel();

        if (transaction.getTransactionType() == TransactionType.DEBIT) {
            account.credit(transaction.getAmount());
        } else {
            account.debit(transaction.getAmount());
        }

        Transaction cancelledTransaction = transactionRepository.save(transaction);

        return transactionMapper.toResponse(cancelledTransaction);
    }
}