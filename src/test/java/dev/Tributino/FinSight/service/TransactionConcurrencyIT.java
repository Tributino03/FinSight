package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.config.ConcurrencySupport;
import dev.Tributino.FinSight.config.TestcontainersConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.transaction.TransactionRequest;
import dev.Tributino.FinSight.enums.AccountType;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.enums.PaymentMethod;
import dev.Tributino.FinSight.enums.TransactionStatus;
import dev.Tributino.FinSight.repository.AccountRepository;
import dev.Tributino.FinSight.repository.CategoryRepository;
import dev.Tributino.FinSight.repository.TransactionRepository;
import dev.Tributino.FinSight.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class TransactionConcurrencyIT {

    private static final LocalDateTime FIXED_DATE = LocalDateTime.of(2026, 1, 10, 10, 0);

    @Autowired private TransactionService transactionService;
    @Autowired private AccountRepository accountRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    private User testUser;
    private Account testAccount;
    private Category expenseCategory;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        testUser = userRepository.save(new User("Test User", "test@finsight.dev", "password123"));
        testAccount = accountRepository.save(
                new Account("Checking Account", AccountType.CHECKING, new BigDecimal("100.00"), testUser));
        expenseCategory = categoryRepository.save(new Category("Market", CategoryType.EXPENSE, testUser));
    }

    @Test
    @DisplayName("Should prevent double spending under concurrent debit requests")
    void shouldPreventDoubleSpendingUnderConcurrentDebitRequests() throws InterruptedException {
        int numberOfThreads = 2;
        ExecutorService executorService = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch readyLatch = new CountDownLatch(numberOfThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());

        TransactionRequest debitRequest = new TransactionRequest(
                new BigDecimal("80.00"), "Concurrent Debit Test", FIXED_DATE, PaymentMethod.DEBIT_CARD);

        for (int i = 0; i < numberOfThreads; i++) {
            executorService.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    transactionService.createDebit(debitRequest, testAccount.getId(), expenseCategory.getId(), testUser);
                    successCount.incrementAndGet();
                } catch (Exception exception) {
                    failureCount.incrementAndGet();
                    failures.add(exception);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(30, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
        executorService.shutdown();
        assertThat(executorService.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        Account updatedAccount = accountRepository.findById(testAccount.getId()).orElseThrow();
        long totalTransactionsSaved = transactionRepository.count();

        assertThat(successCount.get()).isEqualTo(1);
        assertThat(failureCount.get()).isEqualTo(1);
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0)).isInstanceOf(IllegalArgumentException.class).hasMessage("Insufficient balance.");
        assertThat(totalTransactionsSaved).isEqualTo(1L);
        assertThat(updatedAccount.getBalance()).isEqualByComparingTo(new BigDecimal("20.00"));
    }

    @Test
    @DisplayName("Should refund only once under concurrent cancel requests")
    void shouldRefundOnlyOnceUnderConcurrentCancelRequests() throws InterruptedException {
        transactionService.createDebit(
                new TransactionRequest(new BigDecimal("80.00"), "Transaction to be cancelled", FIXED_DATE, PaymentMethod.DEBIT_CARD),
                testAccount.getId(), expenseCategory.getId(), testUser);

        Long transactionId = transactionRepository.findAll().get(0).getId();

        int numberOfThreads = 2;
        ExecutorService executorService = Executors.newFixedThreadPool(numberOfThreads);
        CountDownLatch readyLatch = new CountDownLatch(numberOfThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numberOfThreads);
        AtomicInteger successCount = new AtomicInteger(0);
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < numberOfThreads; i++) {
            executorService.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();
                    transactionService.cancelTransaction(transactionId, testUser);
                    successCount.incrementAndGet();
                } catch (Exception exception) {
                    failures.add(exception);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(30, TimeUnit.SECONDS)).isTrue();
        startLatch.countDown();
        assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
        executorService.shutdown();
        assertThat(executorService.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        Account updatedAccount = accountRepository.findById(testAccount.getId()).orElseThrow();
        TransactionStatus finalStatus = transactionRepository.findById(transactionId).orElseThrow().getTransactionStatus();

        assertThat(failures).isEmpty();
        assertThat(successCount.get()).isEqualTo(numberOfThreads);
        assertThat(finalStatus).isEqualTo(TransactionStatus.CANCELLED);
        assertThat(updatedAccount.getBalance()).isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    @DisplayName("Should not lose a concurrent credit while a cancellation waits for the account lock")
    void shouldNotLoseConcurrentCreditDuringCancellation() throws Exception {
        transactionService.createDebit(
                new TransactionRequest(new BigDecimal("80.00"), "Transaction to be cancelled", FIXED_DATE, PaymentMethod.DEBIT_CARD),
                testAccount.getId(), expenseCategory.getId(), testUser);

        Long transactionId = transactionRepository.findAll().get(0).getId();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        Future<?> cancellation = template.execute(status -> {
            Account lockedAccount = accountRepository.findByIdForUpdate(testAccount.getId()).orElseThrow();
            Future<?> future = executor.submit(() -> transactionService.cancelTransaction(transactionId, testUser));
            awaitBlockedSession();
            lockedAccount.credit(new BigDecimal("50.00"));
            accountRepository.saveAndFlush(lockedAccount);
            return future;
        });

        cancellation.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        Account finalAccount = accountRepository.findById(testAccount.getId()).orElseThrow();
        assertThat(finalAccount.getBalance()).isEqualByComparingTo(new BigDecimal("150.00"));
    }

    @Test
    @DisplayName("Should not revert CANCELLED status when description is updated concurrently with a cancellation")
    void shouldNotRevertCancelledStatusWhenUpdatingDescriptionDuringCancellation() throws Exception {
        transactionService.createDebit(
                new TransactionRequest(new BigDecimal("80.00"), "Original description", FIXED_DATE, PaymentMethod.DEBIT_CARD),
                testAccount.getId(), expenseCategory.getId(), testUser);

        Long transactionId = transactionRepository.findAll().get(0).getId();
        String newDescription = "Updated while cancelling";

        ExecutorService executor = Executors.newSingleThreadExecutor();
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        Future<?> updateFuture = template.execute(status -> {
            transactionRepository.findByIdForUpdate(transactionId).orElseThrow();
            Future<?> future = executor.submit(() -> transactionService.updateDescription(transactionId, newDescription, testUser));
            awaitBlockedSession();
            transactionService.cancelTransaction(transactionId, testUser);
            return future;
        });

        updateFuture.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        Transaction finalTransaction = transactionRepository.findById(transactionId).orElseThrow();
        Account finalAccount = accountRepository.findById(testAccount.getId()).orElseThrow();

        assertThat(finalTransaction.getTransactionStatus()).isEqualTo(TransactionStatus.CANCELLED);
        assertThat(finalTransaction.getDescription()).isEqualTo(newDescription);
        assertThat(finalAccount.getBalance()).isEqualByComparingTo(new BigDecimal("100.00"));
    }

    private void awaitBlockedSession() {
        try {
            boolean blocked = ConcurrencySupport.eventually(Duration.ofSeconds(10), () ->
                    jdbcTemplate.queryForObject(
                            "SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) > 0);
            assertThat(blocked).as("concurrent operation should be waiting for the lock").isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}