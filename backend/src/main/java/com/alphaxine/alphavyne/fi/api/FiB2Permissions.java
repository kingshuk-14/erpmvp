package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the wave B2 Finance reads (the document types and reference kinds get theirs from their definitions). */
@Component
public class FiB2Permissions implements PermissionProvider {
    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(FiB2.P_BALANCE_READ, "View the balance by period of a customer or vendor: opening, debits, credits and closing per month"),
                new PermissionDef(FiB2.P_BUDGET_READ, "View the budget against actual report at G/L account level"),
                new PermissionDef(FiB2.P_REGROUP_READ, "View the regrouping of receivables and payables: credit balances of customers, debit balances of vendors, current and non-current split"),
                new PermissionDef(FiB2.P_CHEQUE_REGISTER_READ, "View the cheque register of a bank account and download the issued-cheque file"),
                new PermissionDef(FiB2.P_TEMPLATE_DRAFT, "Fill a journal from a journal template (the journal is posted the normal way)"));
    }
}
