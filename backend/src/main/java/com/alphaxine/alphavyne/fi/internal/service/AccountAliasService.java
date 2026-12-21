package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * FI-002: the operational chart stays one six-digit chart; a legacy, group or country account number maps to it through alias records (reference kind ACCOUNT_ALIAS), so an import file or a person can
 * use the number they know. The lookup is read-only and fails closed: an unknown alias, an inactive alias or an alias that points at a blocked account is refused with the reason, never guessed.
 * Widening the six-digit code itself is NOT done here: it changes every ledger table and needs approval A-1002.
 */
@Service
public class AccountAliasService {
    private final RecordStores stores;
    private final LedgerStore ledger;

    public AccountAliasService(RecordStores stores, LedgerStore ledger) { this.stores = stores; this.ledger = ledger; }

    public Map<String, Object> resolve(String chart, String number) {
        if (number == null || number.isBlank()) throw new PlatformException.Invalid("Give the account number to resolve.");
        String n = number.trim().toUpperCase();
        String c = chart == null || chart.isBlank() ? null : chart.trim().toUpperCase();
        if (c == null && n.matches("[1-5][0-9]{5}")) return answer(n, "OPERATIONAL", n);
        Doc alias = stores.of("fi").find("ref." + FiA1.ACCOUNT_ALIAS, n).filter(d -> "ACTIVE".equals(d.status()) && (c == null || c.equals(Data.str(d.data(), "chart"))))
                .orElseThrow(() -> new PlatformException.NotFound("No active alias " + n + (c == null ? "" : " in the " + c + " numbering") + " is defined (Finance, Account aliases)."));
        return answer(Data.str(alias.data(), "account"), Data.str(alias.data(), "chart"), n);
    }

    private Map<String, Object> answer(String account, String chart, String asked) {
        List<Account> all = ledger.accounts();
        Account a = all.stream().filter(x -> x.code().equals(account)).findFirst().orElseThrow(() -> new PlatformException.Invalid("The alias points at account " + account + ", which does not exist in the chart."));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("asked", asked); m.put("chart", chart); m.put("account", a.code()); m.put("name", a.name()); m.put("postable", !a.group() && a.active()); m.put("blocked", !a.active());
        return m;
    }
}
