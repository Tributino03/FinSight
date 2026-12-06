package dev.Tributino.FinSight.service;

import dev.Tributino.FinSight.domain.Account;
import dev.Tributino.FinSight.domain.User;
import dev.Tributino.FinSight.dto.account.AccountRequest;
import dev.Tributino.FinSight.dto.account.AccountResponse;
import dev.Tributino.FinSight.mapper.AccountMapper;
import dev.Tributino.FinSight.repository.AccountRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final UserService userService;
    private final AccountMapper accountMapper;

    public AccountService(AccountRepository accountRepository, UserService userService, AccountMapper accountMapper) {
        this.accountRepository = accountRepository;
        this.userService = userService;
        this.accountMapper = accountMapper;
    }

    @Transactional(readOnly = true)
    public AccountResponse findById(Long id, User loggedUser) {
        Account account = findEntityByIdAndUser(id, loggedUser);
        return accountMapper.toResponse(account);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Account findEntityByIdAndUserForUpdate(Long id, User loggedUser) {

        Account account = accountRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Account not found"));

        if (!account.getUser().getId().equals(loggedUser.getId())) {
            throw new AccessDeniedException(
                    "Access denied: This account belongs to another user."
            );
        }

        return account;
    }

    Account findEntityByIdAndUser(Long id, User loggedUser) {
        Account account = accountRepository.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Account not found"));

        if (!account.getUser().getId().equals(loggedUser.getId())) {
            throw new AccessDeniedException("Access denied: This account does not belong to you.");
        }
        return account;
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> findByUserId(Long userId, User loggedUser) {
        if (!userId.equals(loggedUser.getId())) {
            throw new AccessDeniedException("Access denied: You can only list your own accounts.");
        }

        return accountRepository.findByUserId(userId)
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
        Account existingAccount = findEntityByIdAndUser(id, loggedUser);

        existingAccount.updateName(newName);
        Account updatedAccount = accountRepository.save(existingAccount);
        return accountMapper.toResponse(updatedAccount);
    }

    @Transactional
    public void delete(Long id, User loggedUser) {
        Account account = findEntityByIdAndUser(id, loggedUser);
        accountRepository.delete(account);
    }
}