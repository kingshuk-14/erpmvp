package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Checks of the ledger configuration records (FI-039, FI-040). */
public final class FiW3LedgerValidators {
    private FiW3LedgerValidators() {}

    @Component
    public static class LedgerValidator implements RefValidator {
        private final RecordStores stores;
        public LedgerValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Ledgers.LEDGER; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String type = Data.str(cx.data(), "ledgerType"), pr = Data.str(cx.data(), "principle");
            if (!"LEADING".equals(type) && !"NON_LEADING".equals(type)) e.add("Ledger type is LEADING or NON_LEADING.");
            if ("LEADING".equals(type)) {
                String c = Data.str(cx.data(), "companyCode");
                for (var d : W3.refs(stores, FiW3Ledgers.LEDGER)) if ("LEADING".equals(Data.str(d.data(), "ledgerType")) && !d.number().equals(cx.code()) && (c == null || c.isBlank() || Data.str(d.data(), "companyCode") == null || c.equals(Data.str(d.data(), "companyCode"))))
                    e.add("Ledger " + d.number() + " is already the leading ledger" + (c == null || c.isBlank() ? "" : " for company code " + c) + "; a company code has one leading ledger.");
            }
            if (pr != null && !pr.isBlank() && W3.ref(stores, FiW3Ledgers.PRINCIPLE, pr) == null) e.add("Accounting principle " + pr + " does not exist.");
            return e;
        }
    }

    @Component
    public static class PrincipleValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Ledgers.PRINCIPLE; }
        @Override public List<String> validate(Ctx cx) {
            String s = Data.str(cx.data(), "leadingScope");
            return s == null || s.isBlank() || List.of("ALL", "IND_AS", "US_GAAP").contains(s) ? List.of() : List.of("The scope is ALL, IND_AS or US_GAAP.");
        }
    }

    @Component
    public static class LedgerGroupValidator implements RefValidator {
        private final RecordStores stores;
        public LedgerGroupValidator(RecordStores stores) { this.stores = stores; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiW3Ledgers.LEDGER_GROUP; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            for (String s : Data.str(cx.data(), "ledgers").split(",")) if (!s.isBlank() && W3.ref(stores, FiW3Ledgers.LEDGER, s.trim().toUpperCase()) == null) e.add("Ledger " + s.trim() + " does not exist.");
            return e;
        }
    }

    @Component
    public static class PayFileFormatValidator implements RefValidator {
        private static final java.util.regex.Pattern PH = java.util.regex.Pattern.compile("\\{([A-Za-z]+)}");
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Bank.FORMAT; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String type = Data.str(cx.data(), "fileType");
            if (!"PAIN001".equals(type) && !"DELIMITED".equals(type)) e.add("The file type is PAIN001 or DELIMITED.");
            if ("DELIMITED".equals(type) && Data.str(cx.data(), "lineTemplate") == null) e.add("A DELIMITED format needs the line template.");
            for (String k : List.of("headerTemplate", "lineTemplate", "footerTemplate")) {
                String t = Data.str(cx.data(), k);
                if (t == null) continue;
                var m = PH.matcher(t);
                while (m.find()) if (!com.alphaxine.alphavyne.fi.api.FiW3Bank.PLACEHOLDERS.contains(m.group(1))) e.add(k + " uses {" + m.group(1) + "}, which is not a known field.");
            }
            long min = Data.lng(cx.data(), "minAmount"), max = Data.lng(cx.data(), "maxAmount");
            if (min < 0 || max < 0 || (max > 0 && min > max)) e.add("The amount limits must be zero or more, and the smallest not above the largest.");
            long dec = cx.data().get("amountDecimals") == null ? 2 : Data.lng(cx.data(), "amountDecimals");
            if (dec < 0 || dec > 4) e.add("Decimal places are 0 to 4.");
            return e;
        }
    }

    @Component
    public static class StatRuleValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Statutory.RULE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String engine = Data.str(cx.data(), "engine");
            if (engine == null || !com.alphaxine.alphavyne.fi.api.FiW3Statutory.ENGINES.contains(engine)) e.add("The engine is one of " + com.alphaxine.alphavyne.fi.api.FiW3Statutory.ENGINES + ".");
            for (String k : List.of("rateBp", "rateAltBp")) if (cx.data().get(k) != null && (Data.lng(cx.data(), k) < 0 || Data.lng(cx.data(), k) > 10_000)) e.add(k + " is 0 to 10000 basis points.");
            for (String k : List.of("thresholdMinor", "feePerDayMinor", "feeCapMinor", "graceDays")) if (cx.data().get(k) != null && Data.lng(cx.data(), k) < 0) e.add(k + " cannot be negative.");
            if (cx.data().get("roundTo") != null && Data.lng(cx.data(), "roundTo") < 1) e.add("roundTo is 1 or more.");
            String period = Data.str(cx.data(), "period");
            if (period != null && !"MONTH".equals(period) && !"YEAR_DAILY".equals(period)) e.add("The period is MONTH or YEAR_DAILY.");
            String conv = Data.str(cx.data(), "monthConvention");
            if (conv != null && !"PART_IS_FULL".equals(conv) && !"COMPLETE_ONLY".equals(conv)) e.add("The month convention is PART_IS_FULL or COMPLETE_ONLY.");
            if ("YEAR_DAILY".equals(period) && (cx.data().get("dayBasis") == null || Data.lng(cx.data(), "dayBasis") < 1)) e.add("YEAR_DAILY needs the day basis.");
            int signed = (Data.str(cx.data(), "signOffName") != null ? 1 : 0) + (Data.str(cx.data(), "signOffMembership") != null ? 1 : 0) + (Data.str(cx.data(), "signOffDate") != null ? 1 : 0);
            if (signed != 0 && signed != 3) e.add("A sign-off needs the name, the membership number and the date, or none of them.");
            String f = Data.str(cx.data(), "effectiveFrom"), t = Data.str(cx.data(), "effectiveTo");
            if (f != null && t != null && f.compareTo(t) > 0) e.add("The rule ends before it starts.");
            return e;
        }
    }

    @Component
    public static class AccountCurrencyValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Currency.ACCOUNT_CURRENCY; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String account = Data.str(cx.data(), "account"), mode = Data.str(cx.data(), "mode"), cur = Data.str(cx.data(), "currency");
            if (account == null || !account.matches("\\d{6}")) e.add("The account is a 6-digit code.");
            if (!"SINGLE_CURRENCY".equals(mode) && !"LOCAL_ONLY".equals(mode)) e.add("The mode is SINGLE_CURRENCY or LOCAL_ONLY.");
            if ("SINGLE_CURRENCY".equals(mode) && (cur == null || !cur.matches("[A-Z]{3}"))) e.add("SINGLE_CURRENCY needs a three-letter currency code.");
            return e;
        }
    }

    @Component
    public static class ElimRuleValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Group.ELIM_RULE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String kind = Data.str(cx.data(), "kind");
            if (!"PL_PAIR".equals(kind) && !"INVESTMENT_EQUITY".equals(kind)) e.add("The kind is PL_PAIR or INVESTMENT_EQUITY.");
            if (Data.str(cx.data(), "companyA") != null && Data.str(cx.data(), "companyA").equals(Data.str(cx.data(), "companyB"))) e.add("The two companies must differ.");
            String a = Data.str(cx.data(), "accountA"), b = Data.str(cx.data(), "accountB");
            if (a == null || !a.matches("\\d{6}")) e.add("Account A is a 6-digit code.");
            if (b == null || !b.matches("\\d{6}(\\s*,\\s*\\d{6})*")) e.add("Account B is a 6-digit code" + ("INVESTMENT_EQUITY".equals(kind) ? " or a comma separated list of them." : "."));
            if ("PL_PAIR".equals(kind) && b != null && b.contains(",")) e.add("A PL_PAIR has one account B.");
            if ("INVESTMENT_EQUITY".equals(kind)) {
                long bp = cx.data().get("ownershipBp") == null ? 0 : Data.lng(cx.data(), "ownershipBp");
                if (bp < 1 || bp > 10_000) e.add("The ownership share is 1 to 10000 basis points.");
                if (Data.str(cx.data(), "goodwillAccount") == null) e.add("The goodwill account is needed.");
                if (bp < 10_000 && Data.str(cx.data(), "nciAccount") == null) e.add("A share below 10000 needs the non-controlling interest account.");
            }
            return e;
        }
    }

    @Component
    public static class IcClearingValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Group.IC_CLEARING; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            if (Data.str(cx.data(), "companyA") != null && Data.str(cx.data(), "companyA").equals(Data.str(cx.data(), "companyB"))) e.add("The two companies must differ.");
            for (String k : List.of("receivableAccount", "payableAccount")) { String v = Data.str(cx.data(), k); if (v == null || !v.matches("\\d{6}")) e.add(k + " is a 6-digit code."); }
            return e;
        }
    }

    @Component
    public static class RegisterValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Report.REGISTER; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String a = Data.str(cx.data(), "accounts"), p = Data.str(cx.data(), "partners");
            if (a == null && p == null) e.add("Name accounts or partners, or both.");
            if (a != null && !a.matches("\\d{6}(\\s*,\\s*\\d{6})*")) e.add("Accounts are 6-digit codes separated by commas.");
            return e;
        }
    }

    @Component
    public static class EquityComponentValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return com.alphaxine.alphavyne.fi.api.FiW3Report.EQUITY_COMPONENT; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String k = Data.str(cx.data(), "kind"), a = Data.str(cx.data(), "accounts");
            if (!List.of("CAPITAL", "RESERVE", "OCI", "RETAINED").contains(k)) e.add("The kind is CAPITAL, RESERVE, OCI or RETAINED.");
            if (a == null || !a.matches("3\\d{5}(\\s*,\\s*3\\d{5})*")) e.add("Accounts are equity accounts (6 digits starting with 3) separated by commas.");
            return e;
        }
    }
}
