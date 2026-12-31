package com.bankledger.reconciliation;

import java.time.Instant;

import com.bankledger.platform.CurrentUser;
import com.bankledger.platform.Role;
import com.bankledger.reconciliation.ReconciliationService.Report;

import io.swagger.v3.oas.annotations.Operation;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ReconciliationController {

    record ReportResponse(boolean balanced, Instant checkedAt, long wrongEntries, long wrongBalances,
            long wrongBalancesAfter, long wrongTotals) {

        static ReportResponse from(Report report) {
            return new ReportResponse(report.balanced(), report.checkedAt(), report.wrongEntries(),
                    report.wrongBalances(), report.wrongBalancesAfter(), report.wrongTotals());
        }
    }

    private final ReconciliationService service;
    private final CurrentUser currentUser;

    ReconciliationController(ReconciliationService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @Operation(summary = "Check that the whole ledger adds up. Role: ADMIN")
    @GetMapping("/api/v1/admin/reconciliation")
    ReportResponse reconcile() {
        currentUser.requireRole(Role.ADMIN);
        return ReportResponse.from(service.check());
    }
}
