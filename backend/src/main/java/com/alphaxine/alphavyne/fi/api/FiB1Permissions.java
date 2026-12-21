package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave B1 Finance reports (the reference kinds get their own read and update permissions from their definitions). */
@Component
public class FiB1Permissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(FiB1.P_POSTING_CONTROL_READ, "View the posting controls in force (period windows, reconciliation accounts, posting limits, field status) and check a planned posting against them"),
                new PermissionDef(FiB1.P_OUTPUT_PRINT, "Print Finance documents as PDF: customer statement, dunning notice, journal voucher, financial statements"),
                new PermissionDef(FiB1.P_OUTPUT_EMAIL, "E-mail a Finance PDF (customer statement, dunning notice) to a customer from the mail channel"),
                new PermissionDef(FiB1.P_COLLECTIONS_READ, "View the collector worklist: overdue receivables with disputes, promises to pay and the last and next collection activity"));
    }
}
