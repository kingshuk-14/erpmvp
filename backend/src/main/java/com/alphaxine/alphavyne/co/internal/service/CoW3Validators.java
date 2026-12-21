package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Checks of the gap wave W3 Controlling reference kinds. */
public final class CoW3Validators {
    private CoW3Validators() {}

    private static Doc concern(RecordStores stores, String code, List<String> e) {
        Doc c = code == null ? null : stores.of("co").find("ref." + CoPa.CONCERN, code.trim().toUpperCase()).orElse(null);
        if (c == null) e.add("Operating concern " + code + " does not exist.");
        return c;
    }

    @Component
    public static class PaCharacteristicValidator implements RefValidator {
        private final RecordStores stores;
        public PaCharacteristicValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoPa.CHARACTERISTIC; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            concern(stores, Data.str(cx.data(), "concern"), e);
            if (cx.data().get("maxLength") != null && (Data.lng(cx.data(), "maxLength") < 1 || Data.lng(cx.data(), "maxLength") > 200)) e.add("The longest value is between 1 and 200 characters.");
            if (cx.code().contains("=") || cx.code().contains(";")) e.add("A characteristic code cannot contain = or ;.");
            return e;
        }
    }

    @Component
    public static class PaValueFieldValidator implements RefValidator {
        private final RecordStores stores;
        public PaValueFieldValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoPa.VALUE_FIELD; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Doc c = concern(stores, Data.str(cx.data(), "concern"), e);
            String fact = Data.str(cx.data(), "fact");
            if (c != null && fact != null) {
                boolean costing = "COSTING".equals(Data.str(c.data(), "basis"));
                if (List.of("REVENUE", "COGS", "PROJECT_COST", "LABOUR_COST").contains(fact) && !costing) e.add("Fact " + fact + " belongs to a COSTING concern; concern " + c.number() + " is ACCOUNT based.");
                if ("ACTUAL".equals(fact) && costing) e.add("Fact ACTUAL belongs to an ACCOUNT concern; concern " + c.number() + " is COSTING based.");
            }
            String from = Data.str(cx.data(), "elementFrom"), to = Data.str(cx.data(), "elementTo");
            if (from != null && to != null && from.compareTo(to) > 0) e.add("The first cost element is after the last.");
            return e;
        }
    }

    @Component
    public static class PaDerivationValidator implements RefValidator {
        private final RecordStores stores;
        public PaDerivationValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoPa.DERIVATION; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String concern = Data.str(cx.data(), "concern"), target = Data.str(cx.data(), "target"), src = Data.str(cx.data(), "sourceChar");
            if (concern(stores, concern, e) != null) {
                for (String ch : new String[] {target, src}) if (stores.of("co").find("ref." + CoPa.CHARACTERISTIC, ch.trim().toUpperCase()).filter(x -> concern.trim().toUpperCase().equals(Data.str(x.data(), "concern"))).isEmpty()) e.add("Characteristic " + ch + " is not defined in operating concern " + concern + ".");
            }
            if (target != null && target.equalsIgnoreCase(src)) e.add("A rule cannot read the characteristic it fills.");
            if (Data.lng(cx.data(), "priority") < 0) e.add("The priority cannot be negative.");
            return e;
        }
    }

    /** Profitability lines are created by the transfer and by settlement only; the document engine refuses a line typed by hand. */
    @Component
    public static class PaLineHook implements com.alphaxine.alphavyne.platform.records.api.DocHook {
        @Override public String module() { return "co"; }
        @Override public String kind() { return CoPa.LINE; }
        @Override public Doc beforeSave(Doc d, com.alphaxine.alphavyne.platform.security.Principal by, boolean creating) {
            if (creating) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Profitability lines are created by the transfer and by settlement, not by hand.");
            return d;
        }
    }

    @Component
    public static class IcAgreementValidator implements RefValidator {
        private final com.alphaxine.alphavyne.platform.org.api.OrgDirectory org;
        public IcAgreementValidator(com.alphaxine.alphavyne.platform.org.api.OrgDirectory org) { this.org = org; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoIc.AGREEMENT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String pc = Data.str(cx.data(), "providerCompany"), rc = Data.str(cx.data(), "receiverCompany");
            if (pc != null && pc.equals(rc)) e.add("Provider and receiver must be different company codes; use an allocation cycle inside one company.");
            String c1 = pc == null ? null : org.companyCurrency(pc).orElse(null), c2 = rc == null ? null : org.companyCurrency(rc).orElse(null);
            if (c1 == null) e.add("Company code " + pc + " does not exist.");
            if (c2 == null) e.add("Company code " + rc + " does not exist.");
            if (c1 != null && c2 != null && !c1.equals(c2)) e.add("The two companies have different currencies (" + c1 + " and " + c2 + "); a recharge across currencies is not supported.");
            for (String f : new String[] {"providerCostCentre", "receiverCostCentre"}) if (Data.str(cx.data(), f) != null && !org.costCentreExists(Data.str(cx.data(), f))) e.add("Cost centre " + Data.str(cx.data(), f) + " does not exist.");
            if (cx.data().get("markupBp") != null && (Data.lng(cx.data(), "markupBp") < 0 || Data.lng(cx.data(), "markupBp") > 100_000)) e.add("The mark-up is between 0 and 100000 basis points.");
            if (Data.str(cx.data(), "validTo") != null && Data.str(cx.data(), "validFrom") != null && Data.str(cx.data(), "validTo").compareTo(Data.str(cx.data(), "validFrom")) < 0) e.add("Valid to is before valid from.");
            return e;
        }
    }

    @Component
    public static class IcRechargeHook implements com.alphaxine.alphavyne.platform.records.api.DocHook {
        private final CoIcService s;
        public IcRechargeHook(CoIcService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoIc.RECHARGE; }
        @Override public Doc beforeSave(Doc d, com.alphaxine.alphavyne.platform.security.Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, java.util.Map<String, Object> p, com.alphaxine.alphavyne.platform.security.Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class OverheadRuleValidator implements RefValidator {
        private final RecordStores stores;
        private final com.alphaxine.alphavyne.platform.org.api.OrgDirectory org;
        public OverheadRuleValidator(RecordStores stores, com.alphaxine.alphavyne.platform.org.api.OrgDirectory org) { this.stores = stores; this.org = org; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoOverhead.RULE; }

        private static java.util.Set<String> elements(String csv) {
            java.util.Set<String> s = new java.util.LinkedHashSet<>();
            if (csv != null) for (String x : csv.split(",")) if (!x.isBlank()) s.add(x.trim());
            return s;
        }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String type = Data.str(cx.data(), "objectType"), debit = Data.str(cx.data(), "debitElement"), credit = Data.str(cx.data(), "creditElement"), cc = Data.str(cx.data(), "creditCostCentre");
            long rate = cx.data().get("rateBp") == null ? -1 : Data.lng(cx.data(), "rateBp"), seq = cx.data().get("sequence") == null ? 0 : Data.lng(cx.data(), "sequence");
            if (rate < 0 || rate > 1_000_000) e.add("The rate is between 0 and 1000000 basis points.");
            if (debit != null && debit.equals(credit)) e.add("The debit and credit cost elements must differ.");
            if (cc != null && !org.costCentreExists(cc)) e.add("Cost centre " + cc + " does not exist.");
            if ("COST_CENTRE".equals(type)) {
                String c = Data.str(cx.data(), "costCentre");
                if (c == null) e.add("A rule charged on a cost centre names the cost centre.");
                else if (!org.costCentreExists(c)) e.add("Cost centre " + c + " does not exist.");
                else if (c.equals(cc)) e.add("The cost centre charged cannot absorb its own overhead.");
            }
            if ("PRODUCT".equals(type)) for (String b : elements(Data.str(cx.data(), "baseElements"))) if (!List.of("MATERIAL", "ACTIVITY").contains(b) && stores.of("co").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + com.alphaxine.alphavyne.co.api.CoOverhead.RULE).status("ACTIVE").limit(5000)).stream().noneMatch(o -> "PRODUCT".equals(Data.str(o.data(), "objectType")) && b.equals(Data.str(o.data(), "debitElement")))) e.add("A product rule takes MATERIAL, ACTIVITY or the overhead element of another product rule as its base, not " + b + ".");
            if (!"ORDER".equals(type) && Data.str(cx.data(), "orderType") != null) e.add("An order type applies to ORDER rules only.");
            if (Data.str(cx.data(), "orderType") != null && !List.of("CAPEX", "RD", "CAMPAIGN").contains(Data.str(cx.data(), "orderType"))) e.add("Order type is CAPEX, RD or CAMPAIGN.");
            if (Data.str(cx.data(), "validTo") != null && Data.str(cx.data(), "validFrom") != null && Data.str(cx.data(), "validTo").compareTo(Data.str(cx.data(), "validFrom")) < 0) e.add("Valid to is before valid from.");
            java.util.Set<String> base = elements(Data.str(cx.data(), "baseElements"));
            if (debit != null && base.contains(debit)) e.add("The base cannot contain the rule's own overhead element " + debit + ".");
            if (type != null) for (Doc o : stores.of("co").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + com.alphaxine.alphavyne.co.api.CoOverhead.RULE).status("ACTIVE").limit(5000))) {
                if (o.number().equals(cx.code()) || !type.equals(Data.str(o.data(), "objectType"))) continue;
                if (base.contains(Data.str(o.data(), "debitElement")) && Data.lng(o.data(), "sequence") >= seq) e.add("The base takes the overhead element " + Data.str(o.data(), "debitElement") + " of rule " + o.number() + ", which must have a lower sequence.");
                if (o.data().get("debitElement") != null && Data.str(o.data(), "debitElement").equals(debit) && !o.number().equals(cx.code())) e.add("Overhead element " + debit + " is already charged by rule " + o.number() + "; use one element per rule.");
            }
            return e;
        }
    }

    @Component
    public static class OverheadRunHook implements com.alphaxine.alphavyne.platform.records.api.DocHook {
        private final CoOverheadService s;
        public OverheadRunHook(CoOverheadService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoOverhead.RUN; }
        @Override public Doc beforeSave(Doc d, com.alphaxine.alphavyne.platform.security.Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, java.util.Map<String, Object> p, com.alphaxine.alphavyne.platform.security.Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class PayrollMapValidator implements RefValidator {
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoPayroll.MAP; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            boolean cost = "COST".equals(Data.str(cx.data(), "treatment"));
            if (cost && Data.str(cx.data(), "costElement") == null) e.add("A component treated as COST names the cost element.");
            if (!cost && Data.str(cx.data(), "costElement") != null) e.add("An EXCLUDE component names no cost element.");
            return e;
        }
    }

    @Component
    public static class PayrollTransferHook implements com.alphaxine.alphavyne.platform.records.api.DocHook {
        private final CoPayrollService s;
        public PayrollTransferHook(CoPayrollService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoPayroll.TRANSFER; }
        @Override public Doc beforeSave(Doc d, com.alphaxine.alphavyne.platform.security.Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, java.util.Map<String, Object> p, com.alphaxine.alphavyne.platform.security.Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class WipRunHook implements com.alphaxine.alphavyne.platform.records.api.DocHook {
        private final CoWipService s;
        public WipRunHook(CoWipService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoWip.RUN; }
        @Override public Doc beforeSave(Doc d, com.alphaxine.alphavyne.platform.security.Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, java.util.Map<String, Object> p, com.alphaxine.alphavyne.platform.security.Principal by) { return s.onTransition(d, a, p, by); }
    }

    @Component
    public static class PriceChangeHook implements com.alphaxine.alphavyne.platform.records.api.DocHook {
        private final CoPriceChangeService s;
        public PriceChangeHook(CoPriceChangeService s) { this.s = s; }
        @Override public String module() { return "co"; }
        @Override public String kind() { return com.alphaxine.alphavyne.co.api.CoPriceChange.DOC; }
        @Override public Doc beforeSave(Doc d, com.alphaxine.alphavyne.platform.security.Principal by, boolean creating) { return s.beforeSave(d, creating); }
        @Override public Doc onTransition(Doc d, String a, java.util.Map<String, Object> p, com.alphaxine.alphavyne.platform.security.Principal by) { return s.onTransition(d, a, p, by); }
    }
}
