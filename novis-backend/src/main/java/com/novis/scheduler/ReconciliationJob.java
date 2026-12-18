package com.novis.scheduler;

import com.novis.admin.dto.ReconciliationReport;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the ledger reconciliation nightly (02:00 by default) and on demand from the admin page. */
@Component
public class ReconciliationJob {

    private final ReconciliationService reconciliationService;

    public ReconciliationJob(ReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @Scheduled(cron = "${novis.reconciliation.cron:0 0 2 * * *}")
    public void nightly() {
        reconciliationService.run();
    }

    public ReconciliationReport runReconciliation() {
        return reconciliationService.run();
    }
}
