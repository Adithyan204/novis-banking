package com.novis.admin.service;

import com.novis.account.entity.Account;
import com.novis.admin.dto.AdminTransactionDtos.PageResult;
import com.novis.admin.dto.AdminTransactionDtos.Party;
import com.novis.admin.dto.AdminTransactionDtos.Summary;
import com.novis.admin.dto.AdminTransactionDtos.TransactionRow;
import com.novis.auth.entity.User;
import com.novis.common.exception.BadRequestException;
import com.novis.fraud.entity.FraudFlag;
import com.novis.fraud.repository.FraudFlagRepository;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.TransactionRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Bank-wide transaction monitoring for admins: who sent what to whom, with filters. */
@Service
public class AdminTransactionService {
    public static final int MAX_PAGE_SIZE = 1000;

    private final TransactionRepository transactionRepository;
    private final FraudFlagRepository fraudFlagRepository;

    public AdminTransactionService(TransactionRepository transactionRepository,
                                   FraudFlagRepository fraudFlagRepository) {
        this.transactionRepository = transactionRepository;
        this.fraudFlagRepository = fraudFlagRepository;
    }

    /**
     * @param q         matches a name, email, account number or description; a number also matches the transaction id
     * @param status    COMPLETED, FLAGGED, FAILED or PENDING (optional)
     * @param type      TRANSFER or DEPOSIT (optional)
     * @param from      first day to include (optional)
     * @param to        last day to include (optional)
     * @param minAmount only transactions of at least this amount (optional)
     */
    @Transactional(readOnly = true)
    public PageResult<TransactionRow> search(String q, String status, String type, LocalDate from, LocalDate to,
                                             BigDecimal minAmount, int page, int size) {
        Transaction.TransactionStatus statusFilter = parseStatus(status);
        String typeFilter = parseType(type);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);

        Specification<Transaction> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            Join<Transaction, Account> fromAcc = root.join("fromAccount", JoinType.LEFT);
            Join<Account, User> fromUser = fromAcc.join("user", JoinType.LEFT);
            Join<Transaction, Account> toAcc = root.join("toAccount", JoinType.LEFT);
            Join<Account, User> toUser = toAcc.join("user", JoinType.LEFT);

            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            if ("DEPOSIT".equals(typeFilter)) {
                predicates.add(cb.isNull(root.get("fromAccount")));
            } else if ("TRANSFER".equals(typeFilter)) {
                predicates.add(cb.isNotNull(root.get("fromAccount")));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from.atStartOfDay()));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), to.plusDays(1).atStartOfDay()));
            }
            if (minAmount != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("amount"), minAmount));
            }
            if (q != null && !q.isBlank()) {
                String term = q.trim().toLowerCase();
                String like = "%" + term + "%";
                String digits = term.replaceAll("[\\s-]", "");
                List<Predicate> any = new ArrayList<>();
                any.add(cb.like(cb.lower(fromUser.get("email")), like));
                any.add(cb.like(cb.lower(fromUser.get("fullName")), like));
                any.add(cb.like(cb.lower(toUser.get("email")), like));
                any.add(cb.like(cb.lower(toUser.get("fullName")), like));
                any.add(cb.like(cb.lower(root.get("description")), like));
                if (!digits.isEmpty() && digits.chars().allMatch(Character::isDigit)) {
                    any.add(cb.like(fromAcc.get("accountNumber"), "%" + digits + "%"));
                    any.add(cb.like(toAcc.get("accountNumber"), "%" + digits + "%"));
                    if (digits.length() <= 18) {
                        any.add(cb.equal(root.get("id"), Long.parseLong(digits)));
                    }
                }
                predicates.add(cb.or(any.toArray(new Predicate[0])));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"));
        Page<Transaction> result = transactionRepository.findAll(spec, PageRequest.of(safePage, safeSize, sort));

        Map<Long, List<String>> rulesByTx = new HashMap<>();
        List<Long> ids = result.getContent().stream().map(Transaction::getId).toList();
        if (!ids.isEmpty()) {
            for (FraudFlag f : fraudFlagRepository.findByTransactionIdIn(ids)) {
                rulesByTx.computeIfAbsent(f.getTransaction().getId(), k -> new ArrayList<>()).add(f.getRuleTriggered());
            }
        }

        List<TransactionRow> rows = result.getContent().stream()
                .map(t -> toRow(t, rulesByTx.getOrDefault(t.getId(), List.of())))
                .collect(Collectors.toList());
        return new PageResult<>(rows, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        Map<Transaction.TransactionStatus, Long> counts = new EnumMap<>(Transaction.TransactionStatus.class);
        for (Object[] row : transactionRepository.countByStatus()) {
            counts.put((Transaction.TransactionStatus) row[0], ((Number) row[1]).longValue());
        }
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        Transaction.TransactionStatus done = Transaction.TransactionStatus.COMPLETED;
        return new Summary(
                total,
                counts.getOrDefault(done, 0L),
                counts.getOrDefault(Transaction.TransactionStatus.FLAGGED, 0L),
                counts.getOrDefault(Transaction.TransactionStatus.FAILED, 0L),
                counts.getOrDefault(Transaction.TransactionStatus.PENDING, 0L),
                transactionRepository.sumTransferAmount(done),
                transactionRepository.sumDepositAmount(done),
                transactionRepository.countTransfersSince(done, since),
                transactionRepository.sumTransfersSince(done, since));
    }

    private TransactionRow toRow(Transaction t, List<String> rules) {
        boolean deposit = t.getFromAccount() == null;
        String key = t.getIdempotencyKey() == null ? "" : t.getIdempotencyKey();
        String source = !deposit ? "Transfer"
                : key.startsWith("razorpay-") ? "Add Money (Razorpay)"
                : "Welcome / opening deposit";
        return new TransactionRow(
                t.getId(),
                deposit ? "DEPOSIT" : "TRANSFER",
                source,
                t.getStatus() != null ? t.getStatus().name() : null,
                t.getAmount(),
                t.getCurrency(),
                t.getDescription(),
                party(t.getFromAccount()),
                party(t.getToAccount()),
                t.getInitiatedBy() != null ? t.getInitiatedBy().getEmail() : null,
                t.getIpAddress(),
                t.getCreatedAt(),
                t.getCompletedAt(),
                rules);
    }

    private static Party party(Account a) {
        if (a == null) {
            return null;
        }
        User u = a.getUser();
        return new Party(a.getId(), a.getAccountNumber(), u != null ? u.getFullName() : null, u != null ? u.getEmail() : null);
    }

    private static Transaction.TransactionStatus parseStatus(String status) {
        if (status == null || status.isBlank() || status.equalsIgnoreCase("ALL")) {
            return null;
        }
        try {
            return Transaction.TransactionStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Unknown status: " + status);
        }
    }

    private static String parseType(String type) {
        if (type == null || type.isBlank() || type.equalsIgnoreCase("ALL")) {
            return null;
        }
        String t = type.trim().toUpperCase();
        if (!t.equals("TRANSFER") && !t.equals("DEPOSIT")) {
            throw new BadRequestException("Type must be TRANSFER or DEPOSIT");
        }
        return t;
    }
}
