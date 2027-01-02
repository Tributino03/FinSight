package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.account.AccountRequest;
import dev.Tributino.FinSight.dto.account.AccountResponse;
import dev.Tributino.FinSight.enums.AccountType;
import dev.Tributino.FinSight.mapper.AccountMapper;
import dev.Tributino.FinSight.repository.AccountRepository;
import dev.Tributino.FinSight.repository.TransactionRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AccountService Ownership Tests")
class AccountServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @Mock private AccountRepository accountRepository;
    @Mock private UserService userService;
    @Mock private AccountMapper accountMapper;
    @Mock private TransactionRepository transactionRepository;

    private AccountService accountService;

    private User owner;
    private User attacker;
    private Account ownerAccount;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(accountRepository, userService, accountMapper,
                transactionRepository, Clock.fixed(NOW, ZoneOffset.UTC));

        owner = mock(User.class);
        attacker = mock(User.class);
        ownerAccount = mock(Account.class);

        lenient().when(owner.getId()).thenReturn(1L);
        lenient().when(attacker.getId()).thenReturn(2L);
        lenient().when(ownerAccount.getUser()).thenReturn(owner);
    }

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("should create account successfully when user creates for themselves")
        void shouldCreateAccountSuccessfullyWhenUserCreatesForThemselves() {
            AccountRequest request = new AccountRequest("Checking", AccountType.CHECKING, new BigDecimal("100.00"));
            AccountResponse response = mock(AccountResponse.class);

            when(accountRepository.save(any(Account.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(accountMapper.toResponse(any(Account.class))).thenReturn(response);

            AccountResponse result = accountService.create(request, 1L, owner);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(accountRepository).save(any(Account.class));
            verify(accountMapper).toResponse(any(Account.class));
        }

        @Test
        @DisplayName("should throw AccessDeniedException when trying to create account for another user")
        void shouldThrowAccessDeniedExceptionWhenTryingToCreateAccountForAnotherUser() {
            AccountRequest request = new AccountRequest("Checking", AccountType.CHECKING, new BigDecimal("100.00"));

            assertThatThrownBy(() -> accountService.create(request, 1L, attacker))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Access denied: You can only create accounts for yourself.");

            verify(accountRepository, never()).save(any());
            verify(accountMapper, never()).toResponse(any());
        }
    }

    @Nested
    @DisplayName("findById")
    class FindById {

        @Test
        @DisplayName("should return account when user is the owner")
        void shouldReturnAccountWhenUserIsOwner() {
            AccountResponse response = mock(AccountResponse.class);

            when(accountRepository.findById(10L)).thenReturn(Optional.of(ownerAccount));
            when(accountMapper.toResponse(ownerAccount)).thenReturn(response);

            AccountResponse result = accountService.findById(10L, owner);

            assertThat(result).isNotNull().isEqualTo(response);
            verify(accountRepository).findById(10L);
            verify(accountMapper).toResponse(ownerAccount);
        }

        @Test
        @DisplayName("should answer 'not found' when account belongs to another user")
        void shouldThrowNotFoundWhenAccountBelongsToAnotherUser() {
            when(accountRepository.findById(10L)).thenReturn(Optional.of(ownerAccount));

            assertThatThrownBy(() -> accountService.findById(10L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");

            verify(accountMapper, never()).toResponse(any());
        }

        @Test
        @DisplayName("should answer the same 'not found' when the account does not exist")
        void shouldThrowNotFoundWhenAccountDoesNotExist() {
            when(accountRepository.findById(10L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> accountService.findById(10L, owner))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");
        }
    }

    @Nested
    @DisplayName("findEntityByIdAndUserForUpdate")
    class FindEntityForUpdate {

        @Test
        @DisplayName("should return the locked account when user is the owner")
        void shouldReturnLockedAccountForOwner() {
            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(ownerAccount));

            Account result = accountService.findEntityByIdAndUserForUpdate(10L, owner);

            assertThat(result).isSameAs(ownerAccount);
        }

        @Test
        @DisplayName("should answer 'not found' when the locked account belongs to another user")
        void shouldThrowNotFoundForAnotherUsersAccount() {
            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(ownerAccount));

            assertThatThrownBy(() -> accountService.findEntityByIdAndUserForUpdate(10L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");
        }

        @Test
        @DisplayName("should answer the same 'not found' when the account does not exist")
        void shouldThrowNotFoundWhenMissing() {
            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> accountService.findEntityByIdAndUserForUpdate(10L, owner))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");
        }
    }

    @Nested
    @DisplayName("findByUserId")
    class FindByUserId {

        @Test
        @DisplayName("should return accounts when listing own accounts")
        void shouldReturnAccountsWhenListingOwnAccounts() {
            AccountResponse response = mock(AccountResponse.class);

            when(accountRepository.findByUserIdAndArchivedAtIsNull(1L)).thenReturn(List.of(ownerAccount));
            when(accountMapper.toResponse(ownerAccount)).thenReturn(response);

            List<AccountResponse> result = accountService.findByUserId(1L, owner);

            assertThat(result).hasSize(1).contains(response);
            verify(accountRepository).findByUserIdAndArchivedAtIsNull(1L);
        }

        @Test
        @DisplayName("should throw AccessDeniedException when listing accounts from another user")
        void shouldThrowAccessDeniedExceptionWhenListingAccountsFromAnotherUser() {
            assertThatThrownBy(() -> accountService.findByUserId(1L, attacker))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Access denied: You can only list your own accounts.");

            verify(accountRepository, never()).findByUserIdAndArchivedAtIsNull(anyLong());
        }
    }

    @Nested
    @DisplayName("updateName")
    class UpdateName {

        @Test
        @DisplayName("should update account when user is the owner")
        void shouldUpdateAccountWhenUserIsOwner() {
            String newName = "Investment Account";
            AccountResponse response = mock(AccountResponse.class);

            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(ownerAccount));
            when(accountRepository.save(ownerAccount)).thenReturn(ownerAccount);
            when(accountMapper.toResponse(ownerAccount)).thenReturn(response);

            AccountResponse result = accountService.updateName(10L, newName, owner);

            assertThat(result).isEqualTo(response);
            verify(ownerAccount).updateName(newName);
            verify(accountRepository).save(ownerAccount);
        }

        @Test
        @DisplayName("should answer 'not found' and change nothing when updating account of another user")
        void shouldThrowNotFoundWhenUpdatingAnotherUserAccount() {
            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(ownerAccount));

            assertThatThrownBy(() -> accountService.updateName(10L, "Hacked Name", attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");

            verify(ownerAccount, never()).updateName(anyString());
            verify(accountRepository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("delete")
    class Delete {

        @Test
        @DisplayName("should archive instead of deleting when user is the owner")
        void shouldDeleteAccountWhenUserIsOwner() {
            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(ownerAccount));

            accountService.delete(10L, owner);

            verify(ownerAccount).archive(NOW);
            verify(accountRepository, never()).delete(any());
        }

        @Test
        @DisplayName("should answer 'not found' and delete nothing when the account belongs to another user")
        void shouldThrowNotFoundWhenDeletingAnotherUserAccount() {
            when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(ownerAccount));

            assertThatThrownBy(() -> accountService.delete(10L, attacker))
                    .isInstanceOf(EntityNotFoundException.class)
                    .hasMessage("Account not found");

            verify(accountRepository, never()).delete(any());
        }
    }
}