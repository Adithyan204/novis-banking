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
import java.util.Optional;

/**
 * Credits money into an account through the ledger: a COMPLETED transaction with no sender
 * plus one CREDIT ledger entry. Balances stay derived from ledger entries, and the
 * idempotency key guarantees the same deposit is never posted twice.
 */
@Service
public class DepositService {
    private static final Logger log = LoggerFactory.getLogger(DepositService.class);
    private static final String OPENING_KEY_PREFIX = "opening-deposit-";
    // Key used by the first version of the demo seeder; checked so those accounts are not funded twice.
    private static final String LEGACY_DEMO_KEY_PREFIX = "demo-opening-deposit-";

    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public DepositService(TransactionRepository transactionRepository,
                          LedgerEntryRepository ledgerEntryRepository) {
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    /** One-time opening/welcome deposit. Returns false if skipped (zero amount or already funded). */
    @Transactional
    public boolean postOpeningDeposit(User user, Account account, BigDecimal amount, String description) {
        if (account == null) {
            return false;
        }
        if (transactionRepository.findByIdempotencyKey(LEGACY_DEMO_KEY_PREFIX + account.getAccountNumber()).isPresent()) {
            return false;
        }
        return postDeposit(user, account, amount, OPENING_KEY_PREFIX + account.getAccountNumber(), description).isPresent();
    }

    /**
     * Posts a deposit once per idempotency key.
     * @return the new transaction, or empty if the amount is not positive or the key was already used.
     */
    @Transactional
    public Optional<Transaction> postDeposit(User user, Account account, BigDecimal amount,
                                             String idempotencyKey, String description) {
        if (user == null || account == null || amount == null || amount.signum() <= 0) {
            return Optional.empty();
        }
        if (transactionRepository.findByIdempotencyKey(idempotencyKey).isPresent()) {
            return Optional.empty();
        }

        LocalDateTime now = LocalDateTime.now();
        Transaction deposit = Transaction.builder()
                .idempotencyKey(idempotencyKey)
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

        log.info("Deposit of {} {} posted to account {} ({})", amount, account.getCurrency(),
                account.getAccountNumber(), description);
        return Optional.of(deposit);
    }
}
