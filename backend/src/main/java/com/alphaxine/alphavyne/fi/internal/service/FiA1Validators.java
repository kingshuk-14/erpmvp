package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Business rules of the wave A1 Finance reference kinds (what field typing cannot say): ranges, existence of the partner, account or house bank, uniqueness, configured patterns, and the
 * change control that sends a change of sensitive master data through a second person (FI-146). Nothing here is statutory: a pattern applies only when the customer configured one.
 */
public final class FiA1Validators {
    private FiA1Validators() {}

    static final Pattern CODE_ACCOUNT = Pattern.compile("[1-5][0-9]{5}");

    /** FI-146: with fi.masterdata.change_control on, sensitive master data changes only through an approved change request (imports of new records and their roll-back stay possible). */
    static List<String> changeControl(ConfigApi config, RefValidator.Ctx cx, String what) {
        if (!config.bool(FiA1.CFG_CHANGE_CONTROL, "*")) return List.of();
        String s = cx.source();
        if (s != null && (s.startsWith("CHANGE_REQUEST:") || s.startsWith("IMPORT_ROLLBACK:") || (cx.creating() && s.startsWith("IMPORT:")))) return List.of();
        return List.of("Change control is on (fi.masterdata.change_control): " + what + " cannot be changed directly. Raise a master data change request; a second person approves and applies it.");
    }

    static List<String> pattern(ConfigApi config, String key, String value, String label) {
        String p = config.string(key, "*");
        if (value == null || p == null || p.isBlank()) return List.of();
        try { return Pattern.matches(p, value.trim()) ? List.of() : List.of(label + " " + value + " does not match the pattern the company configured (" + key + ").");
        } catch (RuntimeException e) { return List.of("The configured pattern " + key + " is not a valid regular expression: " + e.getMessage()); }
    }

    @Component
    public static class PaymentTermValidator implements RefValidator {
        private final ConfigApi config;
        public PaymentTermValidator(ConfigApi config) { this.config = config; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiA1.PAYMENT_TERM; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(changeControl(config, cx, "payment terms"));
            Map<String, Object> d = cx.data();
            long net = Data.lng(d, "netDays");
            if (net < 0 || net > 3650) e.add("Net days must be between 0 and 3650.");
            String inst = Data.str(d, "instalments");
            if (inst != null) {
                List<PaymentTermsService.Instalment> l = PaymentTermsService.parseInstalments(inst);
                if (l.isEmpty()) e.add("Instalments must look like 30:5000,60:5000 (days:basis points).");
                else {
                    long sum = 0, prev = -1;
                    for (PaymentTermsService.Instalment i : l) {
                        if (i.bp() <= 0) e.add("Every instalment needs a share above zero.");
                        if (i.days() < 0 || i.days() > 3650) e.add("Instalment days must be between 0 and 3650.");
                        if (i.days() <= prev) e.add("Instalment days must increase.");
                        prev = i.days(); sum += i.bp();
                    }
                    if (sum != 10_000) e.add("The instalments add up to " + sum + " basis points; they must add up to 10000.");
                }
            }
            boolean d1 = d.get("discount1Days") != null || d.get("discount1Bp") != null, d2 = d.get("discount2Days") != null || d.get("discount2Bp") != null;
            if (d1 && (d.get("discount1Days") == null || d.get("discount1Bp") == null)) e.add("Discount tier 1 needs both days and basis points.");
            if (d2 && (d.get("discount2Days") == null || d.get("discount2Bp") == null)) e.add("Discount tier 2 needs both days and basis points.");
            if (d2 && !d1) e.add("Discount tier 2 needs tier 1.");
            if (d1 && e.isEmpty()) {
                if (Data.lng(d, "discount1Bp") < 1 || Data.lng(d, "discount1Bp") > 10_000) e.add("Discount tier 1 must be between 1 and 10000 basis points.");
                if (Data.lng(d, "discount1Days") > net) e.add("Discount tier 1 days cannot exceed the net days.");
                if (d2 && (Data.lng(d, "discount2Days") <= Data.lng(d, "discount1Days") || Data.lng(d, "discount2Days") > net)) e.add("Discount tier 2 days must be after tier 1 and not after the net days.");
                if (d2 && (Data.lng(d, "discount2Bp") < 1 || Data.lng(d, "discount2Bp") > 10_000)) e.add("Discount tier 2 must be between 1 and 10000 basis points.");
            }
            return e;
        }
    }

    abstract static class PartnerFi implements RefValidator {
        final ConfigApi config; final MasterDataDirectory md; final String kind, role;
        PartnerFi(ConfigApi config, MasterDataDirectory md, String kind, String role) { this.config = config; this.md = md; this.kind = kind; this.role = role; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return kind; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(changeControl(config, cx, role.toLowerCase(java.util.Locale.ROOT) + " Finance data"));
            if (!md.businessPartnerExists(cx.code()) || !md.businessPartnerHasRole(cx.code(), role)) e.add("Business partner " + cx.code() + " does not exist or is not a " + role.toLowerCase(java.util.Locale.ROOT) + ".");
            return e;
        }
    }

    @Component
    public static class VendorFiValidator extends PartnerFi {
        public VendorFiValidator(ConfigApi config, MasterDataDirectory md) { super(config, md, FiA1.VENDOR_FI, "VENDOR"); }
    }

    @Component
    public static class CustomerFiValidator extends PartnerFi {
        private final LedgerStore ledger;
        public CustomerFiValidator(ConfigApi config, MasterDataDirectory md, LedgerStore ledger) { super(config, md, FiA1.CUSTOMER_FI, "CUSTOMER"); this.ledger = ledger; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(super.validate(cx));
            String recon = Data.str(cx.data(), "reconAccount");
            if (recon != null) {
                Account a = ledger.accounts().stream().filter(x -> x.code().equals(recon)).findFirst().orElse(null);
                if (a == null || !"AR".equals(a.reconType())) e.add("Reconciliation account " + recon + " does not exist or is not an AR reconciliation account.");
            }
            String g = Data.str(cx.data(), "gstins");
            if (g != null) for (String x : g.split(",")) if (!x.isBlank()) e.addAll(pattern(config, FiA1.CFG_GSTIN_PATTERN, x.trim(), "GSTIN"));
            return e;
        }
    }

    @Component
    public static class ShipToValidator implements RefValidator {
        private final ConfigApi config; private final MasterDataDirectory md;
        public ShipToValidator(ConfigApi config, MasterDataDirectory md) { this.config = config; this.md = md; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiA1.CUSTOMER_SHIPTO; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String c = Data.str(cx.data(), "customer");
            if (c != null && !md.businessPartnerHasRole(c, "CUSTOMER")) e.add("Business partner " + c + " is not a customer.");
            e.addAll(pattern(config, FiA1.CFG_GSTIN_PATTERN, Data.str(cx.data(), "gstin"), "GSTIN"));
            return e;
        }
    }

    @Component
    public static class AccountAliasValidator implements RefValidator {
        private final LedgerStore ledger;
        public AccountAliasValidator(LedgerStore ledger) { this.ledger = ledger; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiA1.ACCOUNT_ALIAS; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            List<Account> accounts = ledger.accounts();
            String target = Data.str(cx.data(), "account");
            Account a = accounts.stream().filter(x -> x.code().equals(target)).findFirst().orElse(null);
            if (a == null) e.add("Account " + target + " does not exist.");
            else if (a.group()) e.add("Account " + target + " is a group account; an alias must point to a postable account.");
            if (CODE_ACCOUNT.matcher(cx.code()).matches() && accounts.stream().anyMatch(x -> x.code().equals(cx.code()))) e.add("The alias " + cx.code() + " is itself an account code; an alias may not shadow an account.");
            return e;
        }
    }

    @Component
    public static class HouseBankValidator implements RefValidator {
        private final ConfigApi config;
        public HouseBankValidator(ConfigApi config) { this.config = config; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiA1.HOUSE_BANK; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(changeControl(config, cx, "a house bank"));
            e.addAll(pattern(config, FiA1.CFG_IFSC_PATTERN, Data.str(cx.data(), "ifsc"), "IFSC"));
            return e;
        }
    }

    @Component
    public static class BankAccountValidator implements RefValidator {
        private final ConfigApi config; private final LedgerStore ledger; private final RecordStores stores; private final OrgDirectory org;
        public BankAccountValidator(ConfigApi config, LedgerStore ledger, RecordStores stores, OrgDirectory org) { this.config = config; this.ledger = ledger; this.stores = stores; this.org = org; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiA1.BANK_ACCOUNT; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>(changeControl(config, cx, "a bank account"));
            String company = Data.str(cx.data(), "companyCode"), gl = Data.str(cx.data(), "glAccount"), no = Data.str(cx.data(), "accountNumber");
            if (no != null && !no.matches("[A-Za-z0-9\\-]{4,34}")) e.add("The account number must be 4 to 34 letters, digits or hyphens.");
            Account a = ledger.accounts().stream().filter(x -> x.code().equals(gl)).findFirst().orElse(null);
            if (a == null) e.add("G/L account " + gl + " does not exist.");
            else if (a.group() || a.reconType() != null) e.add("G/L account " + gl + " must be a postable account that is not a reconciliation account.");
            else if (a.type() != com.alphaxine.alphavyne.fi.internal.domain.AccountType.ASSET) e.add("G/L account " + gl + " is not an asset account; a bank account is an asset.");
            else if (!a.active()) e.add("G/L account " + gl + " is blocked for posting.");
            else if (company != null && !ledger.assignedAccounts(company).contains(gl)) e.add("G/L account " + gl + " is not assigned to company code " + company + ".");
            if (cx.active() && gl != null) for (Doc o : stores.of("fi").list(RecordStore.Query.of("ref." + FiA1.BANK_ACCOUNT).limit(2000)))
                if ("ACTIVE".equals(o.status()) && !o.number().equals(cx.code()) && gl.equals(Data.str(o.data(), "glAccount")) && java.util.Objects.equals(company, Data.str(o.data(), "companyCode")))
                    e.add("G/L account " + gl + " already belongs to bank account " + o.number() + "; one G/L account holds one bank account.");
            return e;
        }
    }

    @Component
    public static class BankMatchRuleValidator implements RefValidator {
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiA1.BANK_MATCH_RULE; }
        @Override public List<String> validate(Ctx cx) {
            String c = Data.str(cx.data(), "contains");
            return c != null && c.length() < 3 ? List.of("The phrase must be at least 3 characters, or the rule would catch unrelated lines.") : List.of();
        }
    }

    @Component
    public static class AccrualTemplateValidator implements RefValidator {
        private final LedgerStore ledger;
        public AccrualTemplateValidator(LedgerStore ledger) { this.ledger = ledger; }
        @Override public String module() { return "fi"; }
        @Override public String kind() { return FiDocTypes.ACCRUAL_TEMPLATE; }
        @Override public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            String debit = Data.str(d, "debitAccount"), credit = Data.str(d, "creditAccount"), method = Data.str(d, "method") == null ? "FIXED" : Data.str(d, "method");
            Map<String, Account> accounts = new java.util.HashMap<>();
            ledger.accounts().forEach(a -> accounts.put(a.code(), a));
            for (String[] x : new String[][] {{"Debit account", debit}, {"Credit account", credit}}) {
                Account a = accounts.get(x[1]);
                if (a == null) e.add(x[0] + " " + x[1] + " does not exist.");
                else if (a.group() || a.reconType() != null) e.add(x[0] + " " + x[1] + " must be a postable account that is not a reconciliation account.");
                else if (!a.active()) e.add(x[0] + " " + x[1] + " is blocked for posting.");
            }
            if (debit != null && debit.equals(credit)) e.add("The debit and credit account are the same.");
            java.time.YearMonth first = null, last = null;
            try {
                first = Data.str(d, "firstPeriod") == null ? null : java.time.YearMonth.parse(Data.str(d, "firstPeriod"));
                last = Data.str(d, "lastPeriod") == null ? null : java.time.YearMonth.parse(Data.str(d, "lastPeriod"));
            } catch (java.time.format.DateTimeParseException x) { e.add("A period must look like 2026-04."); }
            if (first != null && last != null && last.isBefore(first)) e.add("The last period is before the first.");
            switch (method) {
                case "FIXED" -> { if (Data.lng(d, "amount") <= 0) e.add("Method FIXED needs an amount above zero."); }
                case "PERCENT_OF_ACCOUNT" -> {
                    if (accounts.get(Data.str(d, "basisAccount")) == null) e.add("Method PERCENT_OF_ACCOUNT needs an existing base account.");
                    long bp = Data.lng(d, "percentBp");
                    if (bp <= 0 || bp > 100_000) e.add("The percentage must be between 1 and 100000 basis points.");
                }
                default -> {
                    if (first == null || last == null) e.add("Method SPREAD needs a first and a last period.");
                    if (Data.lng(d, "totalAmount") <= 0) e.add("Method SPREAD needs a total above zero.");
                }
            }
            return e;
        }
    }
}
