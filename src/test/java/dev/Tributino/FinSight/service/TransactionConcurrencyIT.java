package dev.Tributino.FinSight.service;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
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

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private User testUser;
    private Account testAccount;
    private Category expenseCategory;

    @BeforeEach
    void setUp() {
        transactionRepository.deleteAll();
        accountRepository.deleteAll();
        categoryRepository.deleteAll();
        userRepository.deleteAll();

        testUser = userRepository.save(
                new User(
                        "Test User",
                        "test@finsight.dev",
                        "password123"
                )
        );

        testAccount = accountRepository.save(
                new Account(
                        "Checking Account",
                        AccountType.CHECKING,
                        new BigDecimal("100.00"),
                        testUser
                )
        );

        expenseCategory = categoryRepository.save(
                new Category(
                        "Market",
                        CategoryType.EXPENSE,
                        testUser
                )
        );
    }

    @Test
    @DisplayName("Should prevent double spending under concurrent debit requests")
    void shouldPreventDoubleSpendingUnderConcurrentDebitRequests()
            throws InterruptedException {

        int numberOfThreads = 2;

        ExecutorService executorService =
                Executors.newFixedThreadPool(numberOfThreads);

        CountDownLatch readyLatch =
                new CountDownLatch(numberOfThreads);

        CountDownLatch startLatch =
                new CountDownLatch(1);

        CountDownLatch doneLatch =
                new CountDownLatch(numberOfThreads);

        AtomicInteger successCount =
                new AtomicInteger(0);

        AtomicInteger failureCount =
                new AtomicInteger(0);

        List<Throwable> failures =
                Collections.synchronizedList(new ArrayList<>());

        TransactionRequest debitRequest =
                new TransactionRequest(
                        new BigDecimal("80.00"),
                        "Concurrent Debit Test",
                        LocalDateTime.now(),
                        PaymentMethod.DEBIT_CARD
                );

        for (int i = 0; i < numberOfThreads; i++) {

            executorService.submit(() -> {

                readyLatch.countDown();

                try {
                    startLatch.await();

                    transactionService.createDebit(
                            debitRequest,
                            testAccount.getId(),
                            expenseCategory.getId(),
                            testUser
                    );

                    successCount.incrementAndGet();

                } catch (Exception exception) {

                    failureCount.incrementAndGet();
                    failures.add(exception);

                } finally {
                    doneLatch.countDown();
                }
            });
        }

        boolean allThreadsReady =
                readyLatch.await(5, TimeUnit.SECONDS);

        assertThat(allThreadsReady)
                .as("All threads should be ready")
                .isTrue();

        startLatch.countDown();

        boolean completedInTime =
                doneLatch.await(10, TimeUnit.SECONDS);

        executorService.shutdown();

        assertThat(completedInTime)
                .as("Concurrent operations should finish within the time limit")
                .isTrue();

        assertThat(executorService.awaitTermination(5, TimeUnit.SECONDS))
                .as("Executor should be shut down correctly")
                .isTrue();

        Account updatedAccount =
                accountRepository.findById(testAccount.getId())
                        .orElseThrow();

        long totalTransactionsSaved =
                transactionRepository.count();

        assertThat(successCount.get())
                .as("Exactly one transaction should succeed")
                .isEqualTo(1);

        assertThat(failureCount.get())
                .as("Exactly one transaction should be rejected")
                .isEqualTo(1);

        assertThat(failures)
                .hasSize(1);

        assertThat(failures.get(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Insufficient balance.");

        assertThat(totalTransactionsSaved)
                .as("Only one transaction should be persisted")
                .isEqualTo(1L);

        assertThat(updatedAccount.getBalance())
                .as("The final account balance should be R$ 20.00")
                .isEqualByComparingTo(new BigDecimal("20.00"));
    }

    @Test
    @DisplayName("Should refund only once under concurrent cancel requests")
    void shouldRefundOnlyOnceUnderConcurrentCancelRequests()
            throws InterruptedException {

        transactionService.createDebit(
                new TransactionRequest(
                        new BigDecimal("80.00"),
                        "Transaction to be cancelled",
                        LocalDateTime.now(),
                        PaymentMethod.DEBIT_CARD
                ),
                testAccount.getId(),
                expenseCategory.getId(),
                testUser
        );

        Long transactionId = transactionRepository.findAll().get(0).getId();

        int numberOfThreads = 2;

        ExecutorService executorService =
                Executors.newFixedThreadPool(numberOfThreads);

        CountDownLatch readyLatch = new CountDownLatch(numberOfThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numberOfThreads);

        AtomicInteger successCount = new AtomicInteger(0);
        List<Throwable> failures =
                Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < numberOfThreads; i++) {
            executorService.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await();

                    transactionService.cancelTransaction(
                            transactionId,
                            testUser
                    );

                    successCount.incrementAndGet();

                } catch (Exception exception) {
                    failures.add(exception);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        assertThat(readyLatch.await(5, TimeUnit.SECONDS))
                .as("All threads should be ready")
                .isTrue();

        startLatch.countDown();

        boolean completedInTime = doneLatch.await(10, TimeUnit.SECONDS);

        executorService.shutdown();

        assertThat(completedInTime)
                .as("Concurrent operations should finish within the time limit")
                .isTrue();

        assertThat(executorService.awaitTermination(5, TimeUnit.SECONDS))
                .as("Executor should be shut down correctly")
                .isTrue();

        Account updatedAccount =
                accountRepository.findById(testAccount.getId()).orElseThrow();

        TransactionStatus finalStatus =
                transactionRepository.findById(transactionId)
                        .orElseThrow()
                        .getTransactionStatus();

        assertThat(failures)
                .as("Cancelling twice must be idempotent: no request should fail")
                .isEmpty();

        assertThat(successCount.get())
                .as("Both cancel requests should return success")
                .isEqualTo(numberOfThreads);

        assertThat(finalStatus)
                .as("The transaction should be CANCELLED")
                .isEqualTo(TransactionStatus.CANCELLED);

        assertThat(updatedAccount.getBalance())
                .as("The refund must happen only once: balance should be R$ 100.00, not R$ 180.00")
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    @DisplayName("Should not lose a concurrent credit while a cancellation waits for the account lock")
    void shouldNotLoseConcurrentCreditDuringCancellation() throws Exception {

        transactionService.createDebit(
                new TransactionRequest(
                        new BigDecimal("80.00"),
                        "Transaction to be cancelled",
                        LocalDateTime.now(),
                        PaymentMethod.DEBIT_CARD
                ),
                testAccount.getId(),
                expenseCategory.getId(),
                testUser
        );

        Long transactionId = transactionRepository.findAll().get(0).getId();

        ExecutorService executor = Executors.newSingleThreadExecutor();
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        Future<?> cancellation = template.execute(status -> {

            Account lockedAccount = accountRepository
                    .findByIdForUpdate(testAccount.getId())
                    .orElseThrow();

            Future<?> future = executor.submit(() ->
                    transactionService.cancelTransaction(transactionId, testUser));

            sleep(500);

            lockedAccount.credit(new BigDecimal("50.00"));
            accountRepository.saveAndFlush(lockedAccount);

            return future;
        });

        cancellation.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        Account finalAccount = accountRepository.findById(testAccount.getId()).orElseThrow();

        assertThat(finalAccount.getBalance())
                .as("20 (após débito) + 50 (crédito) + 80 (estorno) = 150")
                .isEqualByComparingTo(new BigDecimal("150.00"));
    }

    @Test
    @DisplayName("Should not revert CANCELLED status when description is updated concurrently with a cancellation")
    void shouldNotRevertCancelledStatusWhenUpdatingDescriptionDuringCancellation() throws Exception {

        transactionService.createDebit(
                new TransactionRequest(
                        new BigDecimal("80.00"),
                        "Original description",
                        LocalDateTime.now(),
                        PaymentMethod.DEBIT_CARD
                ),
                testAccount.getId(),
                expenseCategory.getId(),
                testUser
        );

        Long transactionId = transactionRepository.findAll().get(0).getId();

        String newDescription = "Updated while cancelling";

        ExecutorService executor = Executors.newSingleThreadExecutor();
        TransactionTemplate template = new TransactionTemplate(transactionManager);

        Future<?> updateFuture = template.execute(status -> {

            transactionRepository.findByIdForUpdate(transactionId).orElseThrow();

            Future<?> future = executor.submit(() ->
                    transactionService.updateDescription(transactionId, newDescription, testUser));

            sleep(500);

            transactionService.cancelTransaction(transactionId, testUser);

            return future;
        });

        updateFuture.get(10, TimeUnit.SECONDS);
        executor.shutdown();

        Transaction finalTransaction =
                transactionRepository.findById(transactionId).orElseThrow();

        Account finalAccount =
                accountRepository.findById(testAccount.getId()).orElseThrow();

        assertThat(finalTransaction.getTransactionStatus())
                .as("The CANCELLED status must not be overwritten by a stale entity")
                .isEqualTo(TransactionStatus.CANCELLED);

        assertThat(finalTransaction.getDescription())
                .as("The description update must still be applied")
                .isEqualTo(newDescription);

        assertThat(finalAccount.getBalance())
                .as("20 (após débito) + 80 (estorno) = 100")
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}