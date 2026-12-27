package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.config.ClockConfig;
import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.account.AccountBalanceResponse;
import dev.Tributino.FinSight.dto.account.AccountRequest;
import dev.Tributino.FinSight.dto.account.AccountResponse;
import dev.Tributino.FinSight.mapper.AccountMapper;
import dev.Tributino.FinSight.repository.AccountRepository;
import dev.Tributino.FinSight.repository.TransactionRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final UserService userService;
    private final AccountMapper accountMapper;
    private final TransactionRepository transactionRepository;
    private final Clock clock;

    public AccountService(AccountRepository accountRepository, UserService userService, AccountMapper accountMapper,
                          TransactionRepository transactionRepository, Clock clock) {
        this.accountRepository = accountRepository;
        this.userService = userService;
        this.accountMapper = accountMapper;
        this.transactionRepository = transactionRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AccountResponse findById(Long id, User loggedUser) {
        Account account = findEntityByIdAndUser(id, loggedUser);
        return accountMapper.toResponse(account);
    }

    @Transactional(readOnly = true)
    public AccountBalanceResponse balanceAt(Long id, LocalDate date, User loggedUser) {
        Account account = findEntityByIdAndUser(id, loggedUser);

        LocalDateTime endExclusive = date.plusDays(1).atStartOfDay();
        BigDecimal net = transactionRepository.netAmountBefore(
                id, endExclusive, endExclusive.atZone(ClockConfig.BUSINESS_ZONE).toInstant());

        BigDecimal balance = net == null ? account.getOpeningBalance() : account.getOpeningBalance().add(net);
        return new AccountBalanceResponse(id, date, balance);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Account findEntityByIdAndUserForUpdate(Long id, User loggedUser) {
        return accountRepository.findByIdForUpdate(id)
                .filter(account -> account.getUser().getId().equals(loggedUser.getId()))
                .orElseThrow(() -> new EntityNotFoundException("Account not found"));
    }

    Account findEntityByIdAndUser(Long id, User loggedUser) {
        return accountRepository.findById(id)
                .filter(account -> account.getUser().getId().equals(loggedUser.getId()))
                .orElseThrow(() -> new EntityNotFoundException("Account not found"));
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> findByUserId(Long userId, User loggedUser) {
        if (!userId.equals(loggedUser.getId())) {
            throw new AccessDeniedException("Access denied: You can only list your own accounts.");
        }

        return accountRepository.findByUserIdAndArchivedAtIsNull(userId)
                .stream()
                .map(accountMapper::toResponse)
                .toList();
    }

    @Transactional
    public AccountResponse create(AccountRequest accountRequest, Long userId, User loggedUser) {
        if (!userId.equals(loggedUser.getId())) {
            throw new AccessDeniedException("Access denied: You can only create accounts for yourself.");
        }

        Account newAccount = new Account(
                accountRequest.name(),
                accountRequest.accountType(),
                accountRequest.balance(),
                loggedUser
        );

        Account savedAccount = accountRepository.save(newAccount);
        return accountMapper.toResponse(savedAccount);
    }

    @Transactional
    public AccountResponse updateName(Long id, String newName, User loggedUser) {
        Account existingAccount = findEntityByIdAndUserForUpdate(id, loggedUser);
        existingAccount.updateName(newName);
        Account updatedAccount = accountRepository.save(existingAccount);
        return accountMapper.toResponse(updatedAccount);
    }

    @Transactional
    public void delete(Long id, User loggedUser) {
        Account account = findEntityByIdAndUserForUpdate(id, loggedUser);
        account.archive(Instant.now(clock));
    }
}