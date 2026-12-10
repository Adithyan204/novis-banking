package com.novis.demo;

import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.auth.entity.User;
import com.novis.auth.repository.UserRepository;
import com.novis.transaction.service.OpeningDepositService;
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
 * Creates the bank's admin account on startup, plus an optional sample customer,
 * so the deployed app can be operated without touching the database.
 *
 * Idempotent: on every restart it only fills in what is missing.
 *  - a user is created only when an email and a password are configured
 *  - existing passwords are never overwritten
 *  - the role and KYC status are corrected if needed
 *  - each account is funded at most once, through the ledger
 */
@Component
@ConditionalOnProperty(prefix = "novis.demo", name = "seed-enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final OpeningDepositService openingDepositService;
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
                          OpeningDepositService openingDepositService,
                          PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.openingDepositService = openingDepositService;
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
                log.warn("{} {} not created: no password configured", role, normalizedEmail);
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
            log.info("Seeded {} created: {}", role, normalizedEmail);
        } else if (user.getRole() != role || user.getKycStatus() != User.KycStatus.VERIFIED) {
            user.setRole(role);
            user.setKycStatus(User.KycStatus.VERIFIED);
            user.setUpdatedAt(LocalDateTime.now());
            user = userRepository.save(user);
            log.info("Seeded {} updated with verified KYC: {}", role, normalizedEmail);
        }

        Account account = ensureCheckingAccount(user);
        openingDepositService.postOpeningDeposit(user, account, openingBalance, "Opening deposit");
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
