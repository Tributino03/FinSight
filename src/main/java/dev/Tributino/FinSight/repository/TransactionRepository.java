package dev.Tributino.FinSight.repository;

import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.enums.TransactionType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    @Query("SELECT t FROM Transaction t WHERE t.account.user = :user")
    Page<Transaction> findAllByUser(@Param("user") User user, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transaction t WHERE t.id = :id")
    Optional<Transaction> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT t.account.id FROM Transaction t WHERE t.id = :id AND t.account.user.id = :userId")
    Optional<Long> findAccountIdByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    Page<Transaction> findByAccountId(Long accountId, Pageable pageable);

    Page<Transaction> findByCategoryIdAndAccount_UserId(Long categoryId, Long userId, Pageable pageable);

    Page<Transaction> findByTransactionTypeAndAccount_UserId(TransactionType transactionType, Long userId, Pageable pageable);

    Page<Transaction> findByAccountIdAndTransactionDateBetween(
            Long accountId,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Pageable pageable
    );

    @Query("""
            SELECT SUM(CASE WHEN t.transactionType = dev.Tributino.FinSight.enums.TransactionType.CREDIT
                            THEN t.amount ELSE -t.amount END)
            FROM Transaction t
            WHERE t.account.id = :accountId
              AND t.transactionDate < :endExclusive
              AND (t.transactionStatus = dev.Tributino.FinSight.enums.TransactionStatus.COMPLETED
                   OR (t.transactionStatus = dev.Tributino.FinSight.enums.TransactionStatus.CANCELLED
                       AND t.cancelledAt >= :cutoff))
            """)
    BigDecimal netAmountBefore(@Param("accountId") Long accountId,
                               @Param("endExclusive") LocalDateTime endExclusive,
                               @Param("cutoff") Instant cutoff);
}