package com.novis.admin.controller;

import com.novis.admin.dto.ReconciliationReport;
import com.novis.audit.entity.AuditLog;
import com.novis.audit.repository.AuditLogRepository;
import com.novis.auth.entity.User;
import com.novis.account.entity.Account;
import com.novis.account.repository.AccountRepository;
import com.novis.common.exception.BadRequestException;
import com.novis.common.exception.ResourceNotFoundException;
import com.novis.common.response.ApiResponse;
import com.novis.fraud.dto.FraudFlagResponse;
import com.novis.fraud.dto.ResolveFlagRequest;
import com.novis.fraud.entity.FraudFlag;
import com.novis.fraud.repository.FraudFlagRepository;
import com.novis.kyc.dto.KycDocumentResponse;
import com.novis.kyc.dto.KycReviewRequest;
import com.novis.kyc.entity.KycDocument;
import com.novis.kyc.repository.KycDocumentRepository;
import com.novis.kyc.service.KycService;
import com.novis.scheduler.ReconciliationJob;
import com.novis.transaction.entity.Transaction;
import com.novis.transaction.repository.TransactionRepository;
import com.novis.transaction.service.LedgerService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final KycDocumentRepository kycDocumentRepository;
    private final KycService kycService;
    private final FraudFlagRepository fraudFlagRepository;
    private final TransactionRepository transactionRepository;
    private final LedgerService ledgerService;
    private final AuditLogRepository auditLogRepository;
    private final ReconciliationJob reconciliationJob;
    private final AccountRepository accountRepository;

    @GetMapping("/kyc/pending")
    public ResponseEntity<ApiResponse<List<KycDocumentResponse>>> getPendingKyc() {
        List<KycDocument> pending = kycDocumentRepository.findByStatus(KycDocument.DocumentStatus.PENDING);
        List<KycDocumentResponse> responses = pending.stream()
                .map(d -> new KycDocumentResponse(d.getId(), d.getDocumentType().name(), d.getStatus().name(), d.getRejectionReason(), d.getCreatedAt()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(responses));
    }

    @PostMapping("/kyc/{id}/review")
    public ResponseEntity<ApiResponse<Void>> reviewKyc(@PathVariable Long id, @RequestBody KycReviewRequest request, @AuthenticationPrincipal User admin) {
        kycService.reviewDocument(id, request.action(), request.rejectionReason(), admin.getId());
        return ResponseEntity.ok(ApiResponse.success("Document reviewed", null));
    }

    @GetMapping("/fraud/flags")
    public ResponseEntity<ApiResponse<List<FraudFlagResponse>>> getPendingFraudFlags() {
        List<FraudFlag> pending = fraudFlagRepository.findByStatus(FraudFlag.FlagStatus.PENDING_REVIEW);
        List<FraudFlagResponse> responses = pending.stream()
                .map(f -> new FraudFlagResponse(f.getId(), f.getTransaction().getId(), f.getRuleTriggered(), f.getSeverity().name(), f.getStatus().name(), f.getCreatedAt()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.success(responses));
    }

    /**
     * Approve or reject a held transfer. Accepts APPROVE/APPROVED and REJECT/REJECTED.
     * All pending flags on the same transaction are decided together, a decision can't be
     * made twice, and approval re-checks the sender's balance under a row lock, so money is
     * never posted twice and an account can't be overdrawn by a late approval.
     */
    @PostMapping("/fraud/flags/{id}/resolve")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> resolveFraudFlag(@PathVariable Long id, @RequestBody ResolveFlagRequest request, @AuthenticationPrincipal User admin) {
        FraudFlag flag = fraudFlagRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Fraud flag not found"));
        if (flag.getStatus() != FraudFlag.FlagStatus.PENDING_REVIEW) {
            throw new BadRequestException("This flag was already " + flag.getStatus().name().toLowerCase());
        }

        String action = request.action() == null ? "" : request.action().trim().toUpperCase();
        boolean approve;
        if (action.equals("APPROVE") || action.equals("APPROVED")) {
            approve = true;
        } else if (action.equals("REJECT") || action.equals("REJECTED")) {
            approve = false;
        } else {
            throw new BadRequestException("Action must be APPROVE or REJECT");
        }

        Transaction transaction = flag.getTransaction();
        if (transaction.getStatus() != Transaction.TransactionStatus.FLAGGED
                && transaction.getStatus() != Transaction.TransactionStatus.PENDING) {
            throw new BadRequestException("Transaction #" + transaction.getId() + " is already " + transaction.getStatus().name().toLowerCase());
        }

        if (approve) {
            Account from = accountRepository.findByIdForUpdate(transaction.getFromAccount().getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Sender account not found"));
            BigDecimal fromBalance = ledgerService.getBalance(from.getId());
            if (fromBalance.compareTo(transaction.getAmount()) < 0) {
                throw new BadRequestException("The sender no longer has enough funds (balance " + fromBalance.setScale(2, java.math.RoundingMode.HALF_UP)
                        + "). Reject this transfer instead.");
            }
            BigDecimal toBalance = ledgerService.getBalance(transaction.getToAccount().getId());
            ledgerService.createLedgerEntries(transaction, fromBalance, toBalance);
            transaction.setStatus(Transaction.TransactionStatus.COMPLETED);
            transaction.setCompletedAt(LocalDateTime.now());
        } else {
            transaction.setStatus(Transaction.TransactionStatus.FAILED);
        }
        transactionRepository.save(transaction);

        // Decide every pending flag on this transaction the same way.
        FraudFlag.FlagStatus decision = approve ? FraudFlag.FlagStatus.APPROVED : FraudFlag.FlagStatus.REJECTED;
        List<FraudFlag> siblings = fraudFlagRepository.findByStatus(FraudFlag.FlagStatus.PENDING_REVIEW).stream()
                .filter(f -> f.getTransaction().getId().equals(transaction.getId()))
                .collect(Collectors.toList());
        if (siblings.stream().noneMatch(f -> f.getId().equals(flag.getId()))) {
            siblings.add(flag);
        }
        for (FraudFlag f : siblings) {
            f.setStatus(decision);
            f.setReviewNote(request.reviewNote());
            f.setReviewedBy(admin);
            f.setReviewedAt(LocalDateTime.now());
            fraudFlagRepository.save(f);
        }

        return ResponseEntity.ok(ApiResponse.success(approve ? "Transfer approved and posted" : "Transfer rejected", null));
    }

    @GetMapping("/reconciliation")
    public ResponseEntity<ApiResponse<ReconciliationReport>> runReconciliation() {
        ReconciliationReport report = reconciliationJob.runReconciliation();
        return ResponseEntity.ok(ApiResponse.success(report));
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<ApiResponse<Page<AuditLog>>> getAuditLogs(@RequestParam(required = false) Long userId, Pageable pageable) {
        Page<AuditLog> logs;
        if (userId != null) {
            logs = auditLogRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        } else {
            logs = auditLogRepository.findAll(pageable);
        }
        return ResponseEntity.ok(ApiResponse.success(logs));
    }

    public AdminController(KycDocumentRepository kycDocumentRepository, KycService kycService, FraudFlagRepository fraudFlagRepository, TransactionRepository transactionRepository, LedgerService ledgerService, AuditLogRepository auditLogRepository, ReconciliationJob reconciliationJob, AccountRepository accountRepository) {
        this.kycDocumentRepository = kycDocumentRepository;
        this.kycService = kycService;
        this.fraudFlagRepository = fraudFlagRepository;
        this.transactionRepository = transactionRepository;
        this.ledgerService = ledgerService;
        this.auditLogRepository = auditLogRepository;
        this.reconciliationJob = reconciliationJob;
        this.accountRepository = accountRepository;
    }
}
