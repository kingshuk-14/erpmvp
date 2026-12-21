package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-013 account groups: with the account groups the company defined (number interval and account type), lists the accounts of the chart that fall in no group, in more than one group, or in a group of another type. Read
 * only; it changes no account. Without a group defined there is nothing to check and the report says so.
 */
@Service
public class AccountGroupService {
    private final RecordStores stores;
    private final LedgerStore ledger;

    public AccountGroupService(RecordStores stores, LedgerStore ledger) { this.stores = stores; this.ledger = ledger; }

    public Map<String, Object> check() {
        List<Doc> groups = stores.of("fi").list(RecordStore.Query.of("ref." + FiW1.ACCOUNT_GROUP).status("ACTIVE").limit(2000));
        if (groups.isEmpty()) return Data.mapOf("groups", 0L, "findings", List.of(), "ok", true, "note", "No account group is defined (Admin Console, Module configuration, Account groups), so there is nothing to check.");
        List<Map<String, Object>> findings = new ArrayList<>();
        long checked = 0;
        for (Account a : ledger.accounts()) {
            if (a.group()) continue;
            checked++;
            List<Doc> in = groups.stream().filter(g -> a.code().compareTo(Data.str(g.data(), "numberFrom")) >= 0 && a.code().compareTo(Data.str(g.data(), "numberTo")) <= 0).toList();
            if (in.isEmpty()) findings.add(Data.mapOf("account", a.code(), "name", a.name(), "finding", "NO_GROUP", "detail", "The number is in no account group."));
            else if (in.size() > 1) findings.add(Data.mapOf("account", a.code(), "name", a.name(), "finding", "SEVERAL_GROUPS", "detail", "The number is in the groups " + in.stream().map(Doc::number).toList() + "."));
            else {
                String t = Data.str(in.get(0).data(), "accountType");
                if (t != null && !t.isBlank() && !t.equals(a.type().name())) findings.add(Data.mapOf("account", a.code(), "name", a.name(), "finding", "TYPE_MISMATCH", "detail", "Group " + in.get(0).number() + " is for " + t + " accounts; this account is " + a.type() + "."));
            }
        }
        return Data.mapOf("groups", (long) groups.size(), "accountsChecked", checked, "findings", findings, "ok", findings.isEmpty(), "note", "Read only: no account was changed.");
    }
}
