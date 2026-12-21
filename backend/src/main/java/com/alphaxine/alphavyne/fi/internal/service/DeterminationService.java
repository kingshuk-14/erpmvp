package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.store.DeterminationStore;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account determination (the OBYC / VKOA idea): maps a business event, an account key and the posting dimensions to a GL account.
 * The most specific matching active rule wins (company > tax code > partner group > material group > plant).
 * Rule changes are audited; a rule is switched off (active=false) rather than deleted so history stays explainable.
 */
@Service
public class DeterminationService {
    static final Pattern KEY = Pattern.compile("[A-Z][A-Z0-9_]{1,39}");
    static final Pattern DIM = Pattern.compile("[A-Za-z0-9_.\\-]{1,20}");
    /** Account keys of events that have no posting template (used by internal runs). */
    public static final Map<String, List<String>> INTERNAL_KEYS = Map.of(
            "FX_REVALUATION", List.of("FX_REVAL_ADJ_AR", "FX_REVAL_ADJ_AP", "FX_UNREALISED_GAIN", "FX_UNREALISED_LOSS"),
            "FX_REALISED", List.of("FX_REALISED_GAIN", "FX_REALISED_LOSS"));

    public record Resolved(DeterminationRule rule, Account account) {}

    public record RuleRequest(String eventCode, String accountKey, String companyCode, String materialGroup, String plant,
                              String partnerGroup, String taxCode, String accountCode, String description) {}

    private final DeterminationStore store;
    private final LedgerStore ledger;
    private final AuditLog audit;
    private final Clock clock;

    public DeterminationService(DeterminationStore store, LedgerStore ledger, AuditLog audit, Clock clock) {
        this.store = store;
        this.ledger = ledger;
        this.audit = audit;
        this.clock = clock;
    }

    public List<PostingEvent> events() { return store.events(); }

    public List<DeterminationRule> rules(String eventCode) { return store.rules(eventCode == null || eventCode.isBlank() ? null : eventCode); }

    /** Account keys an event may have rules for. */
    public List<String> keysOf(PostingEvent e) {
        if (e.postable()) return e.lines().stream().map(PostingEvent.EventLine::accountKey).distinct().toList();
        return INTERNAL_KEYS.getOrDefault(e.code(), List.of());
    }

    // ---- resolution ----------------------------------------------------------------------------------------------------

    /**
     * Picks the account for (event, key, company, dimensions). Throws a 422 naming exactly what is missing, so the person
     * configuring the rules knows what to add.
     */
    public Resolved resolve(String event, String accountKey, String company, Map<String, String> dims, Map<String, Account> accounts,
                            Set<String> assigned) {
        Optional<DeterminationRule> best = store.rules(event).stream()
                .filter(r -> r.active() && r.accountKey().equals(accountKey) && r.matches(company, dims))
                .max(java.util.Comparator.comparingInt(DeterminationRule::specificity));
        if (best.isEmpty()) {
            throw new LedgerException("No account determination rule for event " + event + ", account key " + accountKey + ", company code "
                    + company + (dims.isEmpty() ? "" : ", dimensions " + new java.util.TreeMap<>(dims)) + ". Configure one under Admin > Account determination.");
        }
        DeterminationRule r = best.get();
        Account a = accounts.get(r.accountCode());
        String where = "Rule #" + r.id() + " (" + event + "/" + accountKey + ") points to account " + r.accountCode();
        if (a == null) throw new LedgerException(where + ", which does not exist.");
        if (a.group()) throw new LedgerException(where + ", which is a group account.");
        if (!a.active()) throw new LedgerException(where + ", which is inactive.");
        if (!assigned.contains(a.code())) throw new LedgerException(where + ", which is not assigned to company code " + company + ".");
        return new Resolved(r, a);
    }

    // ---- maintenance -------------------------------------------------------------------------------------------------------

    @Transactional
    public DeterminationRule createRule(RuleRequest q, String actor) {
        List<String> errors = new ArrayList<>();
        PostingEvent ev = q.eventCode() == null ? null : store.event(q.eventCode()).orElse(null);
        if (ev == null) errors.add("Business event " + q.eventCode() + " does not exist.");
        String key = q.accountKey() == null ? "" : q.accountKey().trim();
        if (!KEY.matcher(key).matches()) errors.add("Account key must be capital letters, digits and underscores.");
        else if (ev != null && !keysOf(ev).contains(key)) errors.add("Event " + ev.code() + " has no account key " + key + "; valid keys: " + keysOf(ev) + ".");
        String company = dim(q.companyCode(), "Company code", errors);
        String material = dim(q.materialGroup(), "Material group", errors);
        String plant = dim(q.plant(), "Plant", errors);
        String partner = dim(q.partnerGroup(), "Partner group", errors);
        String tax = dim(q.taxCode(), "Tax code", errors);
        if (!company.equals(DeterminationRule.ANY) && ledger.company(company).isEmpty()) errors.add("Company code " + company + " is not set up in Finance.");
        Account acc = q.accountCode() == null ? null : ledger.accounts().stream().filter(a -> a.code().equals(q.accountCode())).findFirst().orElse(null);
        if (acc == null) errors.add("Account " + q.accountCode() + " does not exist.");
        else if (acc.group()) errors.add("Account " + acc.code() + " is a group account.");
        else if (ev != null && ev.postable()) {
            for (PostingEvent.EventLine l : ev.lines()) {
                if (l.accountKey().equals(key) && l.subledger() != null && !l.subledger().equals(acc.reconType())) {
                    errors.add("Key " + key + " is a " + l.subledger() + " sub-ledger line: pick a " + l.subledger() + " reconciliation account.");
                }
                if (l.accountKey().equals(key) && l.subledger() == null && acc.reconType() != null) {
                    errors.add("Key " + key + " is not a sub-ledger line; reconciliation account " + acc.code() + " cannot be used.");
                }
            }
        }
        if (!errors.isEmpty()) throw new LedgerException(errors);

        DeterminationRule r = new DeterminationRule(0, ev.code(), key, company, material, plant, partner, tax, acc.code(),
                q.description() == null ? "" : q.description().trim(), true, Instant.now(clock).truncatedTo(ChronoUnit.MICROS), actor);
        if (store.ruleKeyExists(r)) {
            throw new PlatformException.Conflict("A rule for this event, key and dimensions already exists; change that one instead.");
        }
        long id = store.insertRule(r);
        DeterminationRule saved = store.rule(id).orElse(r);
        audit.record(AuditEvent.of(actor, "fi", "DETERMINATION_RULE_CREATED", "determination_rule", String.valueOf(id))
                .withDetail(ev.code() + "/" + key + " [" + company + "," + material + "," + plant + "," + partner + "," + tax + "] -> " + acc.code()));
        return saved;
    }

    @Transactional
    public DeterminationRule updateRule(long id, String accountCode, String description, Boolean active, String actor) {
        DeterminationRule r = store.rule(id).orElseThrow(() -> new PlatformException.NotFound("Rule " + id + " does not exist."));
        String newAccount = accountCode == null || accountCode.isBlank() ? r.accountCode() : accountCode.trim();
        Account acc = ledger.accounts().stream().filter(a -> a.code().equals(newAccount)).findFirst().orElse(null);
        List<String> errors = new ArrayList<>();
        if (acc == null) errors.add("Account " + newAccount + " does not exist.");
        else if (acc.group()) errors.add("Account " + acc.code() + " is a group account.");
        else {
            PostingEvent ev = store.event(r.eventCode()).orElse(null);
            if (ev != null) for (PostingEvent.EventLine l : ev.lines()) {
                if (l.accountKey().equals(r.accountKey()) && !java.util.Objects.equals(l.subledger(), acc.reconType())) {
                    errors.add("Key " + r.accountKey() + (l.subledger() == null ? " cannot use a reconciliation account." : " needs a " + l.subledger() + " reconciliation account."));
                }
            }
        }
        if (!errors.isEmpty()) throw new LedgerException(errors);
        boolean act = active == null ? r.active() : active;
        String desc = description == null ? r.description() : description.trim();
        store.updateRule(id, newAccount, desc, act);
        audit.record(AuditEvent.of(actor, "fi", "DETERMINATION_RULE_CHANGED", "determination_rule", String.valueOf(id))
                .withBefore(Map.of("account", r.accountCode(), "active", r.active()))
                .withAfter(Map.of("account", newAccount, "active", act)));
        return store.rule(id).orElseThrow();
    }

    private static String dim(String v, String label, List<String> errors) {
        if (v == null || v.isBlank()) return DeterminationRule.ANY;
        String t = v.trim();
        if (!t.equals(DeterminationRule.ANY) && !DIM.matcher(t).matches()) errors.add(label + " may use letters, digits, '_', '-', '.' (max 20), or * for any.");
        return t;
    }

    // ---- defaults -----------------------------------------------------------------------------------------------------------

    /** Starter rules for the default chart of accounts, company '*' (any). Labelled DEMO: they are sample mappings, not advice. */
    private static final String[][] DEFAULT_RULES = {
        {"GR_FOR_PO", "INVENTORY", "140100"}, {"GR_FOR_PO", "GR_IR_CLEARING", "230600"},
        {"GR_SERVICE", "EXPENSE", "550400"}, {"GR_SERVICE", "GR_IR_CLEARING", "230600"},
        // A-764: GR_SERVICE_SUSPENSE has NO starter account for SERVICE_SUSPENSE on purpose (only the GR/IR side is mapped): a blank service type is refused until the owner maps the key.
        {"GR_SERVICE_SUSPENSE", "GR_IR_CLEARING", "230600"},
        {"INVOICE_RECEIPT", "GR_IR_CLEARING", "230600"}, {"INVOICE_RECEIPT", "INPUT_TAX", "170100"}, {"INVOICE_RECEIPT", "AP_RECON", "220100"},
        {"SALES_BILLING", "AR_RECON", "150100"}, {"SALES_BILLING", "REVENUE", "410100"}, {"SALES_BILLING", "OUTPUT_TAX", "230100"},
        {"VENDOR_PAYMENT", "AP_RECON", "220100"}, {"VENDOR_PAYMENT", "BANK", "160200"},
        {"CUSTOMER_RECEIPT", "BANK", "160200"}, {"CUSTOMER_RECEIPT", "AR_RECON", "150100"},
        {"DEPRECIATION_RUN", "DEPRECIATION_EXPENSE", "540100"}, {"DEPRECIATION_RUN", "ACCUMULATED_DEPRECIATION", "110900"},
        {"PAYROLL_POSTING", "SALARY_EXPENSE", "520100"}, {"PAYROLL_POSTING", "SALARY_PAYABLE", "230500"},
        {"PRODUCTION_ORDER_SETTLEMENT", "FINISHED_GOODS_INVENTORY", "140200"}, {"PRODUCTION_ORDER_SETTLEMENT", "PRODUCTION_COST_CLEARING", "510400"},
        {"ASSET_ACQUISITION", "ASSET_COST", "110100"}, {"ASSET_ACQUISITION", "ASSET_CLEARING", "230800"},
        {"ASSET_DISPOSAL", "ACCUMULATED_DEPRECIATION", "110900"}, {"ASSET_DISPOSAL", "DISPOSAL_CLEARING", "160200"}, {"ASSET_DISPOSAL", "DISPOSAL_LOSS", "550700"},
        {"ASSET_DISPOSAL", "ASSET_COST", "110100"}, {"ASSET_DISPOSAL", "DISPOSAL_GAIN", "420400"},
        {"ASSET_REVALUATION", "ASSET_COST", "110100"}, {"ASSET_REVALUATION", "REVALUATION_RESERVE", "320300"}, {"ASSET_REVALUATION", "REVALUATION_LOSS", "551000"},
        {"GI_DELIVERY", "COGS", "510700"}, {"GI_DELIVERY", "INVENTORY", "140100"},
        {"GI_COST_OBJECT", "CONSUMPTION", "510600"}, {"GI_COST_OBJECT", "INVENTORY", "140100"},
        {"INVENTORY_ADJUSTMENT", "INVENTORY", "140100"}, {"INVENTORY_ADJUSTMENT", "INVENTORY_DIFFERENCE", "510800"},
        {"INVOICE_RECEIPT", "PRICE_VARIANCE", "510500"},
        {"SALES_CREDIT_MEMO", "REVENUE", "410100"}, {"SALES_CREDIT_MEMO", "OUTPUT_TAX", "230100"}, {"SALES_CREDIT_MEMO", "AR_RECON", "150100"},
        {"GI_RETURN_DELIVERY", "INVENTORY", "140100"}, {"GI_RETURN_DELIVERY", "COGS", "510700"},
        {"GI_PRODUCTION", "WIP", "140300"}, {"GI_PRODUCTION", "INVENTORY", "140100"},
        {"PRODUCTION_ACTIVITY", "WIP", "140300"}, {"PRODUCTION_ACTIVITY", "ACTIVITY_ABSORPTION", "510400"},
        {"GR_PRODUCTION", "INVENTORY", "140200"}, {"GR_PRODUCTION", "WIP", "140300"},
        {"PRODUCTION_VARIANCE", "PRODUCTION_VARIANCE", "510900"}, {"PRODUCTION_VARIANCE", "WIP", "140300"},
        {"GR_FOR_PO_STD", "INVENTORY", "140100"}, {"GR_FOR_PO_STD", "GR_IR_CLEARING", "230600"}, {"GR_FOR_PO_STD", "PRICE_VARIANCE", "510500"},
        {"FX_REVALUATION", "FX_REVAL_ADJ_AR", "170600"}, {"FX_REVALUATION", "FX_REVAL_ADJ_AP", "230700"},
        {"FX_REVALUATION", "FX_UNREALISED_GAIN", "420300"}, {"FX_REVALUATION", "FX_UNREALISED_LOSS", "550600"},
        {"FX_REALISED", "FX_REALISED_GAIN", "420500"}, {"FX_REALISED", "FX_REALISED_LOSS", "550900"},
        // TDS (WP-02): DEMO mapping of the receivable to the default chart's "TDS / TCS receivable". The write-off expense is mapped to 550800 below (A-724).
        {"VENDOR_PAYMENT_TDS", "AP_RECON", "220100"}, {"VENDOR_PAYMENT_TDS", "BANK", "160200"}, {"VENDOR_PAYMENT_TDS", "TDS_PAYABLE", "230400"},   // WP-03 DEMO mapping to the default chart's "TDS payable"
        {"TDS_CHALLAN_DEPOSIT", "TDS_PAYABLE", "230400"}, {"TDS_CHALLAN_DEPOSIT", "BANK", "160200"},
        {"TDS_RECEIVABLE_BOOK", "TDS_RECEIVABLE", "170500"}, {"TDS_RECEIVABLE_BOOK", "AR_RECON", "150100"}, {"TDS_RECEIVABLE_WRITEOFF", "TDS_RECEIVABLE", "170500"},
        // A-724 (CA, 2026-12-08): the write-off expense is account 550800 "TDS written off" (Alphaxine: "Miscellaneous expenses written off"). Never a receivable or a revenue account, never netted against revenue.
        {"TDS_RECEIVABLE_WRITEOFF", "TDS_WRITEOFF_EXPENSE", "550800"},
        // A-32 (CA, 2026-12-08): retention is a separate receivable, never netted against work done. DEMO mapping to a new asset account; the owner maps Alphaxine's own account.
        {"PROJECT_STAGE_BILLING", "AR_RECON", "150100"}, {"PROJECT_STAGE_BILLING", "RETENTION_RECEIVABLE", "150300"}, {"PROJECT_STAGE_BILLING", "REVENUE", "410100"}, {"PROJECT_STAGE_BILLING", "OUTPUT_TAX", "230100"},
        // A-1302 payables (DEMO mappings to the default chart; the owner maps Alphaxine's own accounts, per expense category with the material group)
        {"AP_NONPO_INVOICE", "EXPENSE", "550400"}, {"AP_NONPO_INVOICE", "INPUT_TAX", "170100"}, {"AP_NONPO_INVOICE", "AP_RECON", "220100"},
        {"AP_NONPO_CREDIT", "EXPENSE", "550400"}, {"AP_NONPO_CREDIT", "INPUT_TAX", "170100"}, {"AP_NONPO_CREDIT", "AP_RECON", "220100"},
        {"VENDOR_ADVANCE", "AP_RECON", "220100"}, {"VENDOR_ADVANCE", "BANK", "160200"},
        {"EXPENSE_CLAIM_BOOK", "EXPENSE", "550500"}, {"EXPENSE_CLAIM_BOOK", "EMPLOYEE_PAYABLE", "230500"},
        {"EXPENSE_REIMBURSEMENT", "EMPLOYEE_PAYABLE", "230500"}, {"EXPENSE_REIMBURSEMENT", "BANK", "160200"},
        // FI-081 (DEMO mappings; the owner maps Alphaxine's own accounts): a small difference to the miscellaneous write-off account, a deducted bank charge to bank charges
        {"PAYMENT_DIFFERENCE_WRITEOFF", "PAYMENT_DIFFERENCE_EXPENSE", "550800"}, {"PAYMENT_DIFFERENCE_WRITEOFF", "AR_RECON", "150100"}, {"BANK_CHARGE_DEDUCTION", "BANK_CHARGE_EXPENSE", "551100"}, {"BANK_CHARGE_DEDUCTION", "AR_RECON", "150100"},
        {"PROJECT_RETENTION_RELEASE", "AR_RECON", "150100"}, {"PROJECT_RETENTION_RELEASE", "RETENTION_RECEIVABLE", "150300"}, {"PROJECT_RETENTION_RELEASE", "OUTPUT_TAX", "230100"},
    };
    /** Example of a more specific rule: raw-material group RM books to the raw-material inventory, other groups to finished goods. */
    private static final String[][] DEFAULT_SPECIFIC = { {"GR_SERVICE", "EXPENSE", "RENT", "550100"}, {"GR_SERVICE", "EXPENSE", "UTILITIES", "550200"}, {"GR_FOR_PO", "INVENTORY", "FG", "140200"}, {"GR_FOR_PO_STD", "INVENTORY", "FG", "140200"}, {"GI_DELIVERY", "INVENTORY", "FG", "140200"}, {"GI_RETURN_DELIVERY", "INVENTORY", "FG", "140200"}, {"GI_PRODUCTION", "INVENTORY", "FG", "140200"}, {"SALES_BILLING", "REVENUE", "INTEREST", "420100"} };

    /** Idempotent: adds the starter rules only when the rule table is completely empty. Returns how many were added. */
    @Transactional
    public int seedDefaultsIfEmpty(String actor) {
        if (!store.rules(null).isEmpty()) return 0;
        Map<String, Account> accounts = new LinkedHashMap<>();
        ledger.accounts().forEach(a -> accounts.put(a.code(), a));
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
        int n = 0;
        for (String[] r : DEFAULT_RULES) {
            if (!accounts.containsKey(r[2])) continue;   // chart was customised: skip what cannot be mapped
            store.insertRule(new DeterminationRule(0, r[0], r[1], "*", "*", "*", "*", "*", r[2], "DEMO starter mapping for the default chart", true, at, actor));
            n++;
        }
        for (String[] r : DEFAULT_SPECIFIC) {
            if (!accounts.containsKey(r[3])) continue;
            store.insertRule(new DeterminationRule(0, r[0], r[1], "*", r[2], "*", "*", "*", r[3], "DEMO: material group " + r[2] + " books to a different account", true, at, actor));
            n++;
        }
        audit.record(AuditEvent.of(actor, "fi", "DETERMINATION_DEFAULTS_SEEDED", "determination_rule", "*").withDetail(n + " starter rules (demo)"));
        return n;
    }
}
