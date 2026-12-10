package com.novis.transaction.service;

import com.novis.account.entity.Account;
import com.novis.auth.entity.User;
import com.novis.transaction.entity.LedgerEntry;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.LedgerEntryRepository;
import com.novis.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Funds a new account through the ledger: a COMPLETED transaction with no sender
 * plus one CREDIT ledger entry. The balance stays derived from ledger entries,
 * and the idempotency key guarantees each account is funded at most once.
 */
@Service
public class OpeningDepositService {
    private static final Logger log = LoggerFactory.getLogger(OpeningDepositService.class);
    private static final String KEY_PREFIX = "opening-deposit-";
    // Key used by the first version of the demo seeder; checked so those accounts are not funded twice.
    private static final String LEGACY_DEMO_KEY_PREFIX = "demo-opening-deposit-";

    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public OpeningDepositService(TransactionRepository transactionRepository,
                                 LedgerEntryRepository ledgerEntryRepository) {
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    /** @return true if a deposit was posted, false if skipped (zero amount or already funded). */
    @Transactional
    public boolean postOpeningDeposit(User user, Account account, BigDecimal amount, String description) {
        if (user == null || account == null || amount == null || amount.signum() <= 0) {
            return false;
        }
        String key = KEY_PREFIX + account.getAccountNumber();
        if (transactionRepository.findByIdempotencyKey(key).isPresent()
                || transactionRepository.findByIdempotencyKey(LEGACY_DEMO_KEY_PREFIX + account.getAccountNumber()).isPresent()) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now();
        Transaction deposit = Transaction.builder()
                .idempotencyKey(key)
                .fromAccount(null)
                .toAccount(account)
                .amount(amount)
                .currency(account.getCurrency())
                .status(Transaction.TransactionStatus.COMPLETED)
                .description(description)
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
                .amount(amount)
                .balanceAfter(currentBalance.add(amount))
                .createdAt(now)
                .build();
        ledgerEntryRepository.save(credit);

        log.info("Opening deposit of {} {} posted to account {}", amount, account.getCurrency(), account.getAccountNumber());
        return true;
    }
}
