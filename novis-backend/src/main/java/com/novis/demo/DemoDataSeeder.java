package com.novis.demo;

import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.auth.entity.User;
import com.novis.auth.repository.UserRepository;
import com.novis.transaction.entity.LedgerEntry;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.LedgerEntryRepository;
import com.novis.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Creates the demo customer and admin on startup so the deployed app is usable
 * without anyone touching the database.
 *
 * Idempotent: on every restart it only fills in what is missing.
 *  - creates the user if absent (existing passwords are never overwritten)
 *  - makes sure the role and KYC status are right
 *  - makes sure the user has a checking account
 *  - funds that account once, through a proper ledger deposit (no editable balance)
 */
@Component
@ConditionalOnProperty(prefix = "novis.demo", name = "seed-enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final String OPENING_DEPOSIT_KEY_PREFIX = "demo-opening-deposit-";

    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${novis.demo.opening-balance:25000}")
    private BigDecimal openingBalance;
    @Value("${novis.demo.customer-name:Demo Customer}")
    private String customerName;
    @Value("${novis.demo.customer-email:}")
    private String customerEmail;
    @Value("${novis.demo.customer-password:}")
    private String customerPassword;
    @Value("${novis.demo.admin-name:Admin User}")
    private String adminName;
    @Value("${novis.demo.admin-email:}")
    private String adminEmail;
    @Value("${novis.demo.admin-password:}")
    private String adminPassword;

    public DemoDataSeeder(UserRepository userRepository,
                          AccountRepository accountRepository,
                          TransactionRepository transactionRepository,
                          LedgerEntryRepository ledgerEntryRepository,
                          PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedUser(customerName, customerEmail, customerPassword, User.Role.CUSTOMER);
        seedUser(adminName, adminEmail, adminPassword, User.Role.ADMIN);
    }

    private void seedUser(String fullName, String email, String rawPassword, User.Role role) {
        if (isBlank(email)) {
            return;
        }
        String normalizedEmail = email.trim().toLowerCase();

        User user = userRepository.findByEmail(normalizedEmail).orElse(null);
        if (user == null) {
            if (isBlank(rawPassword)) {
                log.warn("Demo {} {} not created: no password configured (set DEMO_{}_PASSWORD)",
                        role, normalizedEmail, role.name());
                return;
            }
            user = User.builder()
                    .fullName(fullName)
                    .email(normalizedEmail)
                    .passwordHash(passwordEncoder.encode(rawPassword))
                    .role(role)
                    .kycStatus(User.KycStatus.VERIFIED)
                    .build();
            user = userRepository.save(user);
            log.info("Demo {} created: {}", role, normalizedEmail);
        } else if (user.getRole() != role || user.getKycStatus() != User.KycStatus.VERIFIED) {
            user.setRole(role);
            user.setKycStatus(User.KycStatus.VERIFIED);
            user.setUpdatedAt(LocalDateTime.now());
            user = userRepository.save(user);
            log.info("Demo {} updated to role {} with verified KYC: {}", role, role, normalizedEmail);
        }

        Account account = ensureCheckingAccount(user);
        ensureOpeningDeposit(user, account);
    }

    private Account ensureCheckingAccount(User user) {
        List<Account> accounts = accountRepository.findByUserId(user.getId());
        if (!accounts.isEmpty()) {
            return accounts.get(0);
        }
        Account account = Account.builder()
                .user(user)
                .accountNumber(uniqueAccountNumber())
                .accountType(Account.AccountType.CHECKING)
                .build();
        return accountRepository.save(account);
    }

    /** Funds the account once through the ledger, like a real opening deposit. */
    private void ensureOpeningDeposit(User user, Account account) {
        if (openingBalance == null || openingBalance.signum() <= 0) {
            return;
        }
        String key = OPENING_DEPOSIT_KEY_PREFIX + account.getAccountNumber();
        if (transactionRepository.findByIdempotencyKey(key).isPresent()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        Transaction deposit = Transaction.builder()
                .idempotencyKey(key)
                .fromAccount(null)
                .toAccount(account)
                .amount(openingBalance)
                .currency(account.getCurrency())
                .status(Transaction.TransactionStatus.COMPLETED)
                .description("Opening deposit (demo account)")
                .initiatedBy(user)
                .createdAt(now)
                .completedAt(now)
                .build();
        deposit = transactionRepository.save(deposit);

        BigDecimal currentBalance = ledgerEntryRepository.sumAmountByAccountIdAndEntryType(
                        account.getId(), LedgerEntry.EntryType.CREDIT)
                .subtract(ledgerEntryRepository.sumAmountByAccountIdAndEntryType(
                        account.getId(), LedgerEntry.EntryType.DEBIT));

        LedgerEntry credit = LedgerEntry.builder()
                .transaction(deposit)
                .account(account)
                .entryType(LedgerEntry.EntryType.CREDIT)
                .amount(openingBalance)
                .balanceAfter(currentBalance.add(openingBalance))
                .createdAt(now)
                .build();
        ledgerEntryRepository.save(credit);
        log.info("Opening deposit of {} {} posted to demo account {}",
                openingBalance, account.getCurrency(), account.getAccountNumber());
    }

    private String uniqueAccountNumber() {
        SecureRandom random = new SecureRandom();
        String number;
        do {
            StringBuilder sb = new StringBuilder(10);
            for (int i = 0; i < 10; i++) {
                sb.append(random.nextInt(10));
            }
            number = sb.toString();
        } while (accountRepository.findByAccountNumber(number).isPresent());
        return number;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
