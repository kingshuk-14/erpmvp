package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Checks of the gap wave 2 Controlling records. */
public final class CoW2Validators {
    private CoW2Validators() {}

    @Component
    public static class SettlementRuleValidator implements RefValidator {
        private final RecordStores stores;
        private final OrgDirectory org;
        public SettlementRuleValidator(RecordStores stores, OrgDirectory org) { this.stores = stores; this.org = org; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoW2.SETTLEMENT_RULE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String order = Data.str(cx.data(), "order"), type = Data.str(cx.data(), "receiverType"), rcv = Data.str(cx.data(), "receiver");
            long bp = Data.lng(cx.data(), "shareBp");
            if (bp < 1 || bp > 10_000) e.add("The share must be between 1 and 10000 basis points.");
            Doc o = stores.of("co").find(CoDocTypes.INTORDER, order).orElse(null);
            if (o == null) { e.add("Internal order " + order + " does not exist."); return e; }
            if ("ORDER".equals(type)) {
                if (rcv.equals(order)) e.add("An order cannot settle to itself.");
                else {
                    Doc r = stores.of("co").find(CoDocTypes.INTORDER, rcv).orElse(null);
                    if (r == null) e.add("Receiver order " + rcv + " does not exist.");
                    else if (!r.companyCode().equals(o.companyCode())) e.add("The receiver order belongs to another company code.");
                }
            } else if ("GL".equals(type)) {
                if (rcv == null || !rcv.matches("[A-Za-z0-9_-]{1,40}")) e.add("A G/L receiver is the code of an account-determination group (letters, digits, - and _).");
            } else if ("ASSET".equals(type)) {
                if (!"CAPEX".equals(Data.str(o.data(), "orderType"))) e.add("Only a capex order settles to an asset under construction.");
            } else if (!org.costCentreExists(rcv)) e.add("Receiver cost centre " + rcv + " does not exist.");
            if (cx.active()) {
                long sum = bp;
                for (Doc d : stores.of("co").list(RecordStore.Query.of("ref." + CoW2.SETTLEMENT_RULE).status("ACTIVE").limit(5000)))
                    if (!d.number().equals(cx.code()) && order.equals(Data.str(d.data(), "order"))) sum += Data.lng(d.data(), "shareBp");
                if (sum > 10_000) e.add("The active rules of order " + order + " would total " + sum + " basis points; the most is 10000.");
            }
            return e;
        }
    }

    @Component
    public static class AreaValidator implements RefValidator {
        private final RecordStores stores;
        private final OrgDirectory org;
        public AreaValidator(RecordStores stores, OrgDirectory org) { this.stores = stores; this.org = org; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoW2.AREA; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            List<String> codes = new ArrayList<>();
            for (String c : Data.str(cx.data(), "companyCodes").split(",")) if (!c.isBlank()) codes.add(c.trim());
            if (codes.isEmpty()) e.add("Name at least one company code.");
            if (codes.stream().distinct().count() != codes.size()) e.add("A company code is named twice.");
            for (String c : codes) {
                String cur = org.companyCurrency(c).orElse(null);
                if (cur == null) e.add("Company code " + c + " is not set up.");
                else if (!cur.equals(Data.str(cx.data(), "currency"))) e.add("Company code " + c + " is in " + cur + ", the area in " + Data.str(cx.data(), "currency") + " (a different controlling currency needs translation, which is not built).");
            }
            if (cx.active()) for (Doc o : stores.of("co").list(RecordStore.Query.of("ref." + CoW2.AREA).status("ACTIVE").limit(500))) {
                if (o.number().equals(cx.code())) continue;
                for (String c : Data.str(o.data(), "companyCodes").split(",")) if (codes.contains(c.trim())) e.add("Company code " + c.trim() + " already belongs to area " + o.number() + ".");
            }
            return e;
        }
    }
}
