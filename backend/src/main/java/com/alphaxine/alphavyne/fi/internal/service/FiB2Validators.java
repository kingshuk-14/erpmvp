package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;

/** Checks of the wave B2 Finance records: G/L budget (FI-136) and cheque lots (FI-098). Registered as components. */
public final class FiB2Validators {
    private FiB2Validators() {}

    @org.springframework.stereotype.Component
    public static class BudgetValidator implements RefValidator {
        private final LedgerStore ledger;
        public BudgetValidator(LedgerStore ledger) { this.ledger = ledger; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB2.GL_BUDGET; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String company = Data.str(cx.data(), "companyCode"), account = Data.str(cx.data(), "account");
            if (company == null || ledger.company(company).isEmpty()) e.add("Company code " + company + " is not set up in Finance.");
            Account a = ledger.accounts().stream().filter(x -> x.code().equals(account)).findFirst().orElse(null);
            if (a == null) e.add("The account " + account + " does not exist in the chart."); else if (a.group()) e.add("Account " + account + " is a group account; budget a postable account.");
            long y = Data.lng(cx.data(), "year");
            if (y < 2000 || y > 2200) e.add("The budget year must be four digits, for example 2027.");
            for (int m = 1; m <= 12; m++) if (cx.data().get("m" + m) != null && Data.lng(cx.data(), "m" + m) < 0) e.add("Month " + m + ": a budget amount must not be negative (income and expense are both entered positive).");
            return e;
        }
    }

    @org.springframework.stereotype.Component
    public static class ChequeLotValidator implements RefValidator {
        private final RecordStores stores;
        public ChequeLotValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiB2.CHEQUE_LOT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            long first = Data.lng(cx.data(), "firstNumber"), last = Data.lng(cx.data(), "lastNumber");
            if (first <= 0 || last < first) e.add("The last number must not be below the first, and numbers are positive.");
            if (cx.data().get("nextNumber") != null && (Data.lng(cx.data(), "nextNumber") < first || Data.lng(cx.data(), "nextNumber") > last)) e.add("The next number must lie inside the lot.");
            for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiB2.CHEQUE_LOT).limit(5000))) {
                if (o.number().equals(cx.code()) || !"ACTIVE".equals(o.status())) continue;
                if (!java.util.Objects.equals(Data.str(o.data(), "bankAccount"), Data.str(cx.data(), "bankAccount"))) continue;
                if (!java.util.Objects.equals(Data.str(o.data(), "prefix") == null ? "" : Data.str(o.data(), "prefix"), Data.str(cx.data(), "prefix") == null ? "" : Data.str(cx.data(), "prefix"))) continue;
                if (first <= Data.lng(o.data(), "lastNumber") && last >= Data.lng(o.data(), "firstNumber")) e.add("The numbers overlap lot " + o.number() + " of the same bank account.");
            }
            return e;
        }
    }
}
