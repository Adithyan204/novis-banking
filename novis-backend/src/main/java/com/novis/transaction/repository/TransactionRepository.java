package com.novis.transaction.repository;

import com.novis.transaction.entity.Transaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface TransactionRepository extends JpaRepository<Transaction, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<Transaction> {

    // Admin monitoring summaries
    @org.springframework.data.jpa.repository.Query("SELECT t.status, COUNT(t) FROM Transaction t GROUP BY t.status")
    List<Object[]> countByStatus();

    @org.springframework.data.jpa.repository.Query("SELECT COALESCE(SUM(t.amount), 0) FROM Transaction t WHERE t.status = :status AND t.fromAccount IS NOT NULL")
    java.math.BigDecimal sumTransferAmount(@org.springframework.data.repository.query.Param("status") Transaction.TransactionStatus status);

    @org.springframework.data.jpa.repository.Query("SELECT COALESCE(SUM(t.amount), 0) FROM Transaction t WHERE t.status = :status AND t.fromAccount IS NULL")
    java.math.BigDecimal sumDepositAmount(@org.springframework.data.repository.query.Param("status") Transaction.TransactionStatus status);

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(t) FROM Transaction t WHERE t.status = :status AND t.fromAccount IS NOT NULL AND t.createdAt >= :since")
    long countTransfersSince(@org.springframework.data.repository.query.Param("status") Transaction.TransactionStatus status,
                             @org.springframework.data.repository.query.Param("since") LocalDateTime since);

    @org.springframework.data.jpa.repository.Query("SELECT COALESCE(SUM(t.amount), 0) FROM Transaction t WHERE t.status = :status AND t.fromAccount IS NOT NULL AND t.createdAt >= :since")
    java.math.BigDecimal sumTransfersSince(@org.springframework.data.repository.query.Param("status") Transaction.TransactionStatus status,
                                           @org.springframework.data.repository.query.Param("since") LocalDateTime since);

    Page<Transaction> findByFromAccountIdOrToAccountId(Long fromId, Long toId, Pageable pageable);
    List<Transaction> findByFromAccountIdAndCreatedAtAfter(Long accountId, LocalDateTime after);
    long countByFromAccountIdAndCreatedAtAfter(Long accountId, LocalDateTime after);
    long countByFromAccountIdAndToAccountIdAndStatus(Long fromId, Long toId, Transaction.TransactionStatus status);
    Optional<Transaction> findByIdempotencyKey(String idempotencyKey);
}
