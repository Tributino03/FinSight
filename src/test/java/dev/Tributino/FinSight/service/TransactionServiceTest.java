package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.Category;
import dev.Tributino.FinSight.domain.Transaction;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.transaction.TransactionRequest;
import dev.Tributino.FinSight.dto.transaction.TransactionResponse;
import dev.Tributino.FinSight.enums.CategoryType;
import dev.Tributino.FinSight.enums.PaymentMethod;
import dev.Tributino.FinSight.enums.TransactionStatus;
import dev.Tributino.FinSight.enums.TransactionType;
import dev.Tributino.FinSight.mapper.TransactionMapper;
import dev.Tributino.FinSight.repository.TransactionRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TransactionService Ownership Tests")
class TransactionServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private AccountService accountService;

    @Mock
    private CategoryService categoryService;

    @Mock
    private TransactionMapper transactionMapper;

    private TransactionService transactionService;

    private User owner;
    private User attacker;
    private Account ownerAccount;
    private Category ownerCategory;
    private Transaction ownerTransaction;
    private TransactionRequest transactionRequest;
    private Pageable pageable;

    @BeforeEach
    void setUp() {
        transactionService = new TransactionService(
                transactionRepository,
                accountService,
                categoryService,
                transactionMapper,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        owner = mock(User.class);
        attacker = mock(User.class);
        ownerAccount = mock(Account.class);
        ownerCategory = mock(Category.class);
        ownerTransaction = mock(Transaction.class);
        pageable = mock(Pageable.class);

        transactionRequest = new TransactionRequest(
                new BigDecimal("50.00"),
                "fitness",
                LocalDateTime.of(2026, 1, 10, 10, 0),
                PaymentMethod.DEBIT_CARD
        );

        lenient().when(owner.getId()).thenReturn(1L);
        lenient().when(attacker.getId()).thenReturn(2L);

        lenient().when(ownerAccount.getUser()).thenReturn(owner);
        lenient().when(ownerTransaction.getAccount()).thenReturn(ownerAccount);
    }

    @Nested
    @DisplayName("findById")
    class FindById {

        @Test
        @DisplayName("should return transaction when user is the account owner")
        void shouldReturnTransactionWhenUserIsOwner() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(transactionRepository.findById(100L)).thenReturn(Optional.of(ownerTransaction));
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            TransactionResponse result = transactionService.findById(100L, owner);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(transactionRepository).findById(100L);
            verify(transactionMapper).toResponse(ownerTransaction);
        }

        @Test
        @DisplayName("should answer 'not found' when the transaction belongs to another user")
        void shouldThrowNotFoundWhenTransactionBelongsToAnotherUser() {
            when(transactionRepository.findById(100L)).thenReturn(Optional.of(ownerTransaction));

            assertThatThrownBy(() -> transactionService.findById(100L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Transaction not found");

            verify(transactionMapper, never()).toResponse(any());
        }

        @Test
        @DisplayName("should answer the same 'not found' when the transaction does not exist")
        void shouldThrowNotFoundWhenTransactionDoesNotExist() {
            when(transactionRepository.findById(100L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> transactionService.findById(100L, owner))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Transaction not found");
        }
    }

    @Nested
    @DisplayName("findByAccountId")
    class FindByAccountId {

        @Test
        @DisplayName("should return transactions when account belongs to logged user")
        void shouldReturnTransactionsWhenAccountBelongsToUser() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(accountService.findEntityByIdAndUser(10L, owner)).thenReturn(ownerAccount);
            when(transactionRepository.findByAccountId(10L, pageable)).thenReturn(new PageImpl<>(List.of(ownerTransaction)));
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            List<TransactionResponse> result = transactionService.findByAccountId(10L, owner, pageable).content();

            assertThat(result).hasSize(1).contains(response);
            verify(accountService).findEntityByIdAndUser(10L, owner);
            verify(transactionRepository).findByAccountId(10L, pageable);
        }

        @Test
        @DisplayName("should propagate 'not found' and never query transactions when the account is not the user's")
        void shouldThrowNotFoundWhenAccountBelongsToAnotherUser() {
            when(accountService.findEntityByIdAndUser(10L, attacker))
                    .thenThrow(new EntityNotFoundException("Account not found"));

            assertThatThrownBy(() -> transactionService.findByAccountId(10L, attacker, pageable))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");

            verify(transactionRepository, never()).findByAccountId(10L, pageable);
        }
    }

    @Nested
    @DisplayName("findByCategoryId")
    class FindByCategoryId {

        @Test
        @DisplayName("should query by category AND logged user id when category access is allowed")
        void shouldReturnTransactionsWhenCategoryBelongsToUser() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(categoryService.findEntityByIdAndUser(5L, owner)).thenReturn(ownerCategory);
            when(transactionRepository.findByCategoryIdAndAccount_UserId(5L, 1L, pageable))
                    .thenReturn(new PageImpl<>(List.of(ownerTransaction)));
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            List<TransactionResponse> result = transactionService.findByCategoryId(5L, owner, pageable).content();

            assertThat(result).hasSize(1).contains(response);
            verify(categoryService).findEntityByIdAndUser(5L, owner);
            verify(transactionRepository).findByCategoryIdAndAccount_UserId(5L, 1L, pageable);
        }

        @Test
        @DisplayName("should scope a shared (system) category to the caller, using the caller's id and not another user's")
        void shouldScopeSystemCategoryToCaller() {
            Category systemCategory = mock(Category.class);
            when(categoryService.findEntityByIdAndUser(5L, attacker)).thenReturn(systemCategory);
            when(transactionRepository.findByCategoryIdAndAccount_UserId(5L, 2L, pageable))
                    .thenReturn(new PageImpl<>(List.of()));

            List<TransactionResponse> result = transactionService.findByCategoryId(5L, attacker, pageable).content();

            assertThat(result).isEmpty();
            verify(transactionRepository).findByCategoryIdAndAccount_UserId(5L, 2L, pageable);
            verify(transactionRepository, never())
                    .findByCategoryIdAndAccount_UserId(eq(5L), eq(1L), any());
        }

        @Test
        @DisplayName("should propagate 'not found' and never query transactions when the category is not the user's")
        void shouldThrowNotFoundWhenCategoryBelongsToAnotherUser() {
            when(categoryService.findEntityByIdAndUser(5L, attacker))
                    .thenThrow(new EntityNotFoundException("Category not found"));

            assertThatThrownBy(() -> transactionService.findByCategoryId(5L, attacker, pageable))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Category not found");

            verifyNoInteractions(transactionRepository);
        }
    }

    @Nested
    @DisplayName("createDebit")
    class CreateDebit {

        @Test
        @DisplayName("should throw RuntimeException when database fails while saving created debit")
        void shouldThrowRuntimeExceptionWhenDatabaseFailsOnCreateDebit() {
            when(ownerCategory.getCategoryType()).thenReturn(CategoryType.EXPENSE);
            when(accountService.findEntityByIdAndUserForUpdate(anyLong(), any(User.class))).thenReturn(ownerAccount);
            when(categoryService.findEntityByIdAndUser(anyLong(), any(User.class))).thenReturn(ownerCategory);
            when(transactionRepository.save(any(Transaction.class)))
                    .thenThrow(new RuntimeException("Database connection timeout"));

            assertThatThrownBy(() -> transactionService.createDebit(
                    transactionRequest,
                    10L,
                    20L,
                    owner
            ))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("Database connection timeout");

            verify(transactionRepository).save(any(Transaction.class));
            verifyNoInteractions(transactionMapper);
        }
    }

    @Nested
    @DisplayName("createCredit")
    class CreateCredit {

        @Test
        @DisplayName("should throw RuntimeException when database fails while saving created credit")
        void shouldThrowRuntimeExceptionWhenDatabaseFailsOnCreateCredit() {
            when(ownerCategory.getCategoryType()).thenReturn(CategoryType.INCOME);
            when(accountService.findEntityByIdAndUserForUpdate(anyLong(), any(User.class))).thenReturn(ownerAccount);
            when(categoryService.findEntityByIdAndUser(anyLong(), any(User.class))).thenReturn(ownerCategory);
            when(transactionRepository.save(any(Transaction.class)))
                    .thenThrow(new RuntimeException("Database connection timeout"));

            assertThatThrownBy(() -> transactionService.createCredit(
                    transactionRequest,
                    10L,
                    20L,
                    owner
            ))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("Database connection timeout");

            verify(transactionRepository).save(any(Transaction.class));
            verifyNoInteractions(transactionMapper);
        }
    }

    @Nested
    @DisplayName("updateDescription")
    class UpdateDescription {

        @Test
        @DisplayName("should update description using a locked read when user is the owner")
        void shouldUpdateDescriptionWhenUserIsOwner() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            TransactionResponse result =
                    transactionService.updateDescription(100L, "new description", owner);

            assertThat(result).isEqualTo(response);
            verify(ownerTransaction).updateDescription("new description");
            verify(transactionRepository, never()).findById(anyLong());
        }

        @Test
        @DisplayName("should answer 'not found' and change nothing when the transaction belongs to another user")
        void shouldThrowNotFoundWhenUpdatingAnotherUserTransaction() {
            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));

            assertThatThrownBy(() -> transactionService.updateDescription(100L, "hacked", attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Transaction not found");

            verify(ownerTransaction, never()).updateDescription(any());
            verifyNoInteractions(transactionMapper);
        }
    }

    @Nested
    @DisplayName("cancelTransaction")
    class CancelTransaction {

        @Test
        @DisplayName("should cancel debit, refund the account and lock account before transaction")
        void shouldCancelDebitWhenUserIsOwner() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(transactionRepository.findAccountIdByIdAndUserId(100L, 1L)).thenReturn(Optional.of(10L));
            when(accountService.findEntityByIdAndUserForUpdate(10L, owner)).thenReturn(ownerAccount);
            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));
            when(ownerTransaction.getTransactionStatus()).thenReturn(TransactionStatus.COMPLETED);
            when(ownerTransaction.getTransactionType()).thenReturn(TransactionType.DEBIT);
            when(ownerTransaction.getAmount()).thenReturn(new BigDecimal("50.00"));
            when(transactionRepository.save(ownerTransaction)).thenReturn(ownerTransaction);
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            TransactionResponse result = transactionService.cancelTransaction(100L, owner);

            assertThat(result).isEqualTo(response);
            verify(ownerTransaction).cancel(NOW);
            verify(ownerAccount).credit(new BigDecimal("50.00"));
            verify(ownerAccount, never()).debit(any());

            InOrder lockOrder = inOrder(transactionRepository, accountService);
            lockOrder.verify(transactionRepository).findAccountIdByIdAndUserId(100L, 1L);
            lockOrder.verify(accountService).findEntityByIdAndUserForUpdate(10L, owner);
            lockOrder.verify(transactionRepository).findByIdForUpdate(100L);
            lockOrder.verify(transactionRepository).save(ownerTransaction);
        }

        @Test
        @DisplayName("should cancel credit and debit the account")
        void shouldCancelCreditWhenUserIsOwner() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(transactionRepository.findAccountIdByIdAndUserId(100L, 1L)).thenReturn(Optional.of(10L));
            when(accountService.findEntityByIdAndUserForUpdate(10L, owner)).thenReturn(ownerAccount);
            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));
            when(ownerTransaction.getTransactionStatus()).thenReturn(TransactionStatus.COMPLETED);
            when(ownerTransaction.getTransactionType()).thenReturn(TransactionType.CREDIT);
            when(ownerTransaction.getAmount()).thenReturn(new BigDecimal("50.00"));
            when(transactionRepository.save(ownerTransaction)).thenReturn(ownerTransaction);
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            TransactionResponse result = transactionService.cancelTransaction(100L, owner);

            assertThat(result).isEqualTo(response);
            verify(ownerTransaction).cancel(NOW);
            verify(ownerAccount).debit(new BigDecimal("50.00"));
            verify(ownerAccount, never()).credit(any());
        }

        @Test
        @DisplayName("should return success without touching the balance when transaction is already cancelled")
        void shouldBeIdempotentWhenTransactionIsAlreadyCancelled() {
            TransactionResponse response = mock(TransactionResponse.class);

            when(transactionRepository.findAccountIdByIdAndUserId(100L, 1L)).thenReturn(Optional.of(10L));
            when(accountService.findEntityByIdAndUserForUpdate(10L, owner)).thenReturn(ownerAccount);
            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));
            when(ownerTransaction.getTransactionStatus()).thenReturn(TransactionStatus.CANCELLED);
            when(transactionMapper.toResponse(ownerTransaction)).thenReturn(response);

            TransactionResponse result = transactionService.cancelTransaction(100L, owner);

            assertThat(result).isEqualTo(response);
            verify(ownerTransaction, never()).cancel(any());
            verify(ownerAccount, never()).credit(any());
            verify(ownerAccount, never()).debit(any());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw EntityNotFoundException when transaction does not exist")
        void shouldThrowEntityNotFoundExceptionWhenTransactionDoesNotExist() {
            when(transactionRepository.findAccountIdByIdAndUserId(100L, 1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> transactionService.cancelTransaction(100L, owner))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Transaction not found");

            verifyNoInteractions(accountService);
            verify(transactionRepository, never()).findByIdForUpdate(anyLong());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        @DisplayName("should answer the same 'not found' when the transaction belongs to another user, without touching the account")
        void shouldThrowNotFoundWhenTransactionBelongsToAnotherUser() {
            when(transactionRepository.findAccountIdByIdAndUserId(100L, 2L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> transactionService.cancelTransaction(100L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Transaction not found");

            verifyNoInteractions(accountService);
            verify(transactionRepository, never()).findByIdForUpdate(anyLong());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        @DisplayName("should still refuse when the locked transaction belongs to another user (defense in depth)")
        void shouldRefuseWhenLockedTransactionBelongsToAnotherUser() {
            when(transactionRepository.findAccountIdByIdAndUserId(100L, 2L)).thenReturn(Optional.of(10L));
            when(accountService.findEntityByIdAndUserForUpdate(10L, attacker)).thenReturn(ownerAccount);
            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));

            assertThatThrownBy(() -> transactionService.cancelTransaction(100L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Transaction not found");

            verify(ownerTransaction, never()).cancel(any());
            verify(transactionRepository, never()).save(any());
        }

        @Test
        @DisplayName("should throw RuntimeException when database fails while saving cancelled transaction")
        void shouldThrowRuntimeExceptionWhenDatabaseFailsOnCancel() {
            when(transactionRepository.findAccountIdByIdAndUserId(100L, 1L)).thenReturn(Optional.of(10L));
            when(accountService.findEntityByIdAndUserForUpdate(10L, owner)).thenReturn(ownerAccount);
            when(transactionRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(ownerTransaction));
            when(ownerTransaction.getTransactionStatus()).thenReturn(TransactionStatus.COMPLETED);
            when(ownerTransaction.getTransactionType()).thenReturn(TransactionType.DEBIT);
            when(ownerTransaction.getAmount()).thenReturn(new BigDecimal("50.00"));

            when(transactionRepository.save(any(Transaction.class)))
                    .thenThrow(new RuntimeException("Database connection timeout"));

            assertThatThrownBy(() -> transactionService.cancelTransaction(100L, owner))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("Database connection timeout");

            verify(transactionRepository).save(any(Transaction.class));
            verifyNoInteractions(transactionMapper);
        }
    }
}