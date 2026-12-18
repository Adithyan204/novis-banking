package com.novis.account.controller;

import com.novis.account.dto.AccountResponse;
import com.novis.account.dto.AccountSummaryResponse;
import com.novis.account.entity.Account;
import com.novis.account.service.AccountService;
import com.novis.auth.entity.User;
import com.novis.common.response.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;
    private final com.novis.transaction.repository.TransactionRepository transactionRepository;

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AccountSummaryResponse>> getMyAccounts(@AuthenticationPrincipal User user) {
        List<Account> accounts = accountService.getMyAccounts(user.getId());
        List<AccountResponse> responses = accounts.stream()
                .map(a -> new AccountResponse(a.getId(), a.getAccountNumber(), a.getAccountType().name(),
                        a.getCurrency(), a.getStatus().name(), a.getBalance(), a.getCreatedAt()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(new AccountSummaryResponse(responses)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<AccountResponse>> getAccount(@PathVariable Long id, @AuthenticationPrincipal User user) {
        Account a = accountService.getAccountById(id, user.getId());
        AccountResponse response = new AccountResponse(a.getId(), a.getAccountNumber(), a.getAccountType().name(),
                a.getCurrency(), a.getStatus().name(), a.getBalance(), a.getCreatedAt());
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    /** Transactions in and out of one of the caller's own accounts, newest first. */
    @GetMapping("/{id}/transactions")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<com.novis.account.dto.PagedResponse<com.novis.account.dto.AccountTransactionResponse>>> getAccountTransactions(
            @PathVariable Long id,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal User user) {
        Account account = accountService.getAccountById(id, user.getId()); // throws if not the caller's account
        int safeSize = Math.min(Math.max(size, 1), 100);
        org.springframework.data.domain.Page<com.novis.transaction.entity.Transaction> result =
                transactionRepository.findByFromAccountIdOrToAccountId(account.getId(), account.getId(),
                        org.springframework.data.domain.PageRequest.of(Math.max(page, 0), safeSize,
                                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt")
                                        .and(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "id"))));
        List<com.novis.account.dto.AccountTransactionResponse> rows = result.getContent().stream()
                .map(t -> toAccountTransaction(t, account.getId()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(new com.novis.account.dto.PagedResponse<>(
                rows, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages())));
    }

    private static com.novis.account.dto.AccountTransactionResponse toAccountTransaction(
            com.novis.transaction.entity.Transaction t, Long accountId) {
        Account from = t.getFromAccount();
        Account to = t.getToAccount();
        boolean incoming = to != null && to.getId().equals(accountId);
        Account other = incoming ? from : to;
        String key = t.getIdempotencyKey() == null ? "" : t.getIdempotencyKey();
        String source = from != null ? "Transfer"
                : key.startsWith("razorpay-") ? "Add Money (Razorpay)"
                : "Welcome / opening deposit";
        return new com.novis.account.dto.AccountTransactionResponse(
                t.getId(), t.getIdempotencyKey(),
                from != null ? from.getId() : null,
                to != null ? to.getId() : null,
                t.getAmount(), t.getCurrency(),
                t.getStatus() != null ? t.getStatus().name() : null,
                t.getDescription(), t.getCreatedAt(),
                incoming ? "IN" : "OUT",
                other != null && other.getUser() != null ? other.getUser().getFullName() : null,
                other != null ? other.getAccountNumber() : null,
                source);
    }

    public AccountController(AccountService accountService,
                             com.novis.transaction.repository.TransactionRepository transactionRepository) {
        this.accountService = accountService;
        this.transactionRepository = transactionRepository;
    }
}
