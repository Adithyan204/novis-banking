package com.novis.admin.controller;

import com.novis.admin.dto.AdminTransactionDtos.PageResult;
import com.novis.admin.dto.AdminTransactionDtos.Summary;
import com.novis.admin.dto.AdminTransactionDtos.TransactionRow;
import com.novis.admin.service.AdminTransactionService;
import com.novis.common.response.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Admin-only (secured by /api/admin/**): monitor every transaction in the bank. */
@RestController
@RequestMapping("/api/admin/transactions")
public class AdminTransactionController {

    private final AdminTransactionService service;

    public AdminTransactionController(AdminTransactionService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResult<TransactionRow>>> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        return ResponseEntity.ok(ApiResponse.success(service.search(q, status, type, from, to, minAmount, page, size)));
    }

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<Summary>> summary() {
        return ResponseEntity.ok(ApiResponse.success(service.summary()));
    }
}
