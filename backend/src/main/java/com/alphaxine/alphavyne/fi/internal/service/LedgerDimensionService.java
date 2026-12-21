package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.AccountType;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Ledger dimensions on every journal line (A-1300): derivation, master and lock checks, and the per-account field control. Everything here is behind
 * {@code fi.ledger.dimensions.enabled} (default off); with the switch off {@link #prepare} returns the draft WITHOUT dimensions and reads nothing.
 *
 * <p>Derivation, per line, only fills what the line did not name, and never overrides a value the caller gave:
 * <ol>
 *   <li>cost centre: the account's default (rule record);</li>
 *   <li>project: from the WBS element (provider: Project System);</li>
 *   <li>profit centre: from the cost centre (provider: Controlling profit-centre assignment), else from the project, else the account's default, else {@code fi.ledger.dimensions.default_profit_centre};</li>
 *   <li>segment: from the profit centre (provider: Controlling profit-centre master), else the account's default, else {@code fi.ledger.dimensions.default_segment}.</li>
 * </ol>
 * A dimension an account FORBIDS is never derived. Then every dimension that is set must exist, be active and not locked (provider, fail closed: a kind nobody serves is refused), the
 * Controlling period lock applies to a line with a cost centre, project or WBS element, and the account's REQUIRED dimensions must be present.
 * Field control per account comes from the reference kind LEDGER_DIM_RULE (code = account); {@code fi.ledger.dimensions.required.expense / .income} name dimensions required on every account of that type
 * that has no rule of its own. No default value ships.
 */
@Service
public class LedgerDimensionService implements LedgerDimensionPolicy {
    private final ConfigApi config;
    private final RecordStores stores;
    private final List<LedgerDimensionProvider> providers;

    public LedgerDimensionService(ConfigApi config, RecordStores stores, List<LedgerDimensionProvider> providers) {
        this.config = config; this.stores = stores; this.providers = providers == null ? List.of() : providers;
    }

    @Override public boolean enabled(String companyCode) { return config.bool(FiLedgerDims.CFG_ENABLED, companyCode); }

    /** The rule record of one account: status per dimension and the defaults. */
    public record Rule(String account, Map<Kind, String> control, Map<Kind, String> defaults) {
        String of(Kind k) { String c = control.get(k); return c == null || c.isBlank() ? FiLedgerDims.OPTIONAL : c; }
    }

    /** All active rules by account (a read of the reference records). */
    public Map<String, Rule> rules() {
        Map<String, Rule> out = new LinkedHashMap<>();
        for (Doc d : stores.of("fi").list(RecordStore.Query.of("ref." + FiLedgerDims.LEDGER_DIM_RULE).status("ACTIVE").limit(5000))) {
            Map<Kind, String> control = new EnumMap<>(Kind.class), defaults = new EnumMap<>(Kind.class);
            for (Kind k : Kind.values()) {
                String c = Data.str(d.data(), k.field());
                if (c != null) control.put(k, c);
                String v = Data.str(d.data(), "default" + Character.toUpperCase(k.field().charAt(0)) + k.field().substring(1));
                if (v != null) defaults.put(k, v);
            }
            out.put(d.number(), new Rule(d.number(), control, defaults));
        }
        return out;
    }

    /** The dimensions an account requires by its type when it has no rule of its own (configuration lists them by field name, comma separated). */
    private Set<Kind> requiredByType(Account a, String company) {
        String key = a.type() == AccountType.EXPENSE ? FiLedgerDims.CFG_REQUIRED_EXPENSE : a.type() == AccountType.INCOME ? FiLedgerDims.CFG_REQUIRED_INCOME : null;
        Set<Kind> out = new LinkedHashSet<>();
        if (key == null) return out;
        for (String f : config.string(key, company).split(",")) {
            Kind k = Kind.ofField(f.trim());
            if (k != null) out.add(k);
        }
        return out;
    }

    private String status(Rule rule, Set<Kind> byType, Kind k) {
        if (rule != null) return rule.of(k);
        return byType.contains(k) ? FiLedgerDims.REQUIRED : FiLedgerDims.OPTIONAL;
    }

    private LedgerDimensionProvider providerFor(Kind k) {
        for (LedgerDimensionProvider p : providers) if (p.kinds().contains(k)) return p;
        return null;
    }

    private String derive(String company, Kind from, String fromCode, Kind to, LocalDate date) {
        if (fromCode == null) return null;
        for (LedgerDimensionProvider p : providers) {
            Optional<String> v = p.kinds().contains(from) || p.kinds().contains(to) ? p.derive(company, from, fromCode, to, date) : Optional.empty();
            if (v.isPresent() && !v.get().isBlank()) return v.get().trim();
        }
        return null;
    }

    /**
     * Keeps, of the dimensions a request names for all its lines, those the account does not forbid (a request-wide cost object must not make the vendor or bank line of the same document fail).
     */
    @Override
    public Inheritance inheritance(String company, Map<String, Account> accounts) {
        if (!enabled(company)) return (a, d) -> null;
        Map<String, Rule> rules = rules();
        return (account, inherited) -> inheritable(company, account, inherited, rules, accounts);
    }

    LineDimensions inheritable(String company, String account, LineDimensions inherited, Map<String, Rule> rules, Map<String, Account> accounts) {
        if (inherited == null) return null;
        Rule r = rules.get(account);
        Account a = accounts.get(account);
        Set<Kind> byType = a == null ? Set.of() : requiredByType(a, company);
        LineDimensions out = inherited;
        for (Kind k : Kind.values()) if (FiLedgerDims.FORBIDDEN.equals(status(r, byType, k))) out = LineDimensions.with(out, k, null);
        return out;
    }

    @Override
    public Draft prepare(Company co, Draft d, Map<String, Account> accounts, List<String> errors) {
        if (!enabled(co.code())) return LedgerDimensionPolicy.withoutDimensions(d);
        Map<String, Rule> rules = rules();
        String defPc = blankToNull(config.string(FiLedgerDims.CFG_DEFAULT_PC, co.code())), defSeg = blankToNull(config.string(FiLedgerDims.CFG_DEFAULT_SEGMENT, co.code()));
        boolean lockCheck = config.bool(FiLedgerDims.CFG_CHECK_PERIOD_LOCK, co.code());
        List<Draft.DraftLine> out = new ArrayList<>();
        Map<String, String> verdicts = new LinkedHashMap<>();   // "kind|code" -> problem or "" (each master checked once per entry)
        boolean controlling = false;
        int n = 0;
        for (Draft.DraftLine l : d.lines()) {
            n++;
            Account a = l == null || l.account() == null ? null : accounts.get(l.account());
            if (l == null || a == null) { out.add(l); continue; }   // the validator already reported the line
            Rule rule = rules.get(a.code());
            Set<Kind> byType = requiredByType(a, co.code());
            LineDimensions given = LineDimensions.normalise(l.dims());
            LineDimensions x = given;

            // forbidden and explicit: refuse; forbidden and absent: never derived
            for (Kind k : Kind.values()) {
                if (FiLedgerDims.FORBIDDEN.equals(status(rule, byType, k)) && LineDimensions.value(x, k) != null)
                    errors.add("Line " + n + ": account " + a.code() + " does not allow a " + k.label().toLowerCase() + " (ledger dimension rule); remove it.");
            }
            // derivation
            x = fill(x, Kind.COST_CENTRE, rule == null ? null : rule.defaults().get(Kind.COST_CENTRE), rule, byType);
            if (LineDimensions.value(x, Kind.PROJECT) == null && LineDimensions.value(x, Kind.WBS) != null && allowed(rule, byType, Kind.PROJECT))
                x = fill(x, Kind.PROJECT, derive(co.code(), Kind.WBS, x.wbs(), Kind.PROJECT, d.date()), rule, byType);
            if (LineDimensions.value(x, Kind.PROFIT_CENTRE) == null && allowed(rule, byType, Kind.PROFIT_CENTRE)) {
                String pc = null;
                if (x != null && x.costCentre() != null) pc = derive(co.code(), Kind.COST_CENTRE, x.costCentre(), Kind.PROFIT_CENTRE, d.date());
                if (pc == null && x != null && x.project() != null) pc = derive(co.code(), Kind.PROJECT, x.project(), Kind.PROFIT_CENTRE, d.date());
                if (pc == null && rule != null) pc = rule.defaults().get(Kind.PROFIT_CENTRE);
                if (pc == null) pc = defPc;
                x = fill(x, Kind.PROFIT_CENTRE, pc, rule, byType);
            }
            if (LineDimensions.value(x, Kind.SEGMENT) == null && allowed(rule, byType, Kind.SEGMENT)) {
                String sg = x != null && x.profitCentre() != null ? derive(co.code(), Kind.PROFIT_CENTRE, x.profitCentre(), Kind.SEGMENT, d.date()) : null;
                if (sg == null && rule != null) sg = rule.defaults().get(Kind.SEGMENT);
                if (sg == null) sg = defSeg;
                x = fill(x, Kind.SEGMENT, sg, rule, byType);
            }
            // masters and locks
            for (Kind k : Kind.values()) {
                String v = LineDimensions.value(x, k);
                if (v == null) continue;
                String problem = verdicts.computeIfAbsent(k + "|" + v, key -> checkMaster(co.code(), k, v, d.date()));
                if (!problem.isEmpty()) errors.add("Line " + n + ": " + problem);
            }
            if (x != null && (x.costCentre() != null || x.project() != null || x.wbs() != null)) controlling = true;
            // required
            for (Kind k : Kind.values()) {
                if (FiLedgerDims.REQUIRED.equals(status(rule, byType, k)) && LineDimensions.value(x, k) == null)
                    errors.add("Line " + n + ": account " + a.code() + " requires a " + k.label().toLowerCase() + " (ledger dimension rule) and none was given or could be derived.");
            }
            out.add(l.withDims(x));
        }
        if (controlling && lockCheck && d.date() != null) {
            for (LedgerDimensionProvider p : providers)
                if (p.periodLocked(co.code(), d.date())) { errors.add("The Controlling period " + d.date().toString().substring(0, 7) + " is locked: a line with a cost centre, project or WBS element cannot be posted in it."); break; }
        }
        if (errors.isEmpty() && config.bool(com.alphaxine.alphavyne.fi.api.FiW3Ledgers.CFG_ZERO_BALANCE, co.code())) out = zeroBalance(co, d, out, accounts, errors);
        return new Draft(d.companyCode(), d.date(), d.type(), d.scope(), d.narration(), d.reference(), List.copyOf(out), d.reversalOf());
    }

    /**
     * FI-008 zero balancing: the lines of a document are totalled per (profit centre, segment); every total that is not zero is cancelled by a line on the configured clearing account that carries the same
     * profit centre and segment, and the opposite amount lands in the bucket it came from. Receivable, payable, tax and bank lines are NOT split, so the clearing account shows each profit centre's net position
     * (see approval A-1313). Not applied to reversals (they invert an original that already carries the balancing lines) or to opening, migration and closing entries. One currency per document, else refused.
     */
    private List<Draft.DraftLine> zeroBalance(Company co, Draft d, List<Draft.DraftLine> lines, Map<String, Account> accounts, List<String> errors) {
        if (d.reversalOf() != null || d.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.OPENING || d.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.MIGRATION || d.type() == com.alphaxine.alphavyne.fi.internal.domain.EntryType.CLOSING) return lines;
        Map<String, long[]> net = new LinkedHashMap<>();
        Map<String, LineDimensions> dims = new LinkedHashMap<>();
        Set<String> currencies = new java.util.HashSet<>();
        for (Draft.DraftLine l : lines) {
            if (l == null) return lines;
            LineDimensions x = LineDimensions.normalise(l.dims());
            LineDimensions key = x == null ? null : LineDimensions.of(null, x.profitCentre(), x.segment(), null, null);
            String k = key == null ? "" : key.profitCentre() + "|" + key.segment();
            dims.putIfAbsent(k, key);
            net.computeIfAbsent(k, z -> new long[1])[0] += l.debitOrZero() - l.creditOrZero();
            currencies.add(l.currency() == null || l.currency().isBlank() ? co.localCurrency() : l.currency());
        }
        if (net.size() < 2) return lines;
        if (net.values().stream().allMatch(v -> v[0] == 0)) return lines;
        if (currencies.size() > 1) { errors.add("Zero balancing by profit centre needs one currency in the document; this one has " + currencies + "."); return lines; }
        String acct = blankToNull(config.string(com.alphaxine.alphavyne.fi.api.FiW3Ledgers.CFG_ZERO_BALANCE_ACCOUNT, co.code()));
        Account a = acct == null ? null : accounts.get(acct);
        if (a == null || a.reconType() != null) { errors.add("The lines belong to different profit centres or segments and the zero-balancing account (" + com.alphaxine.alphavyne.fi.api.FiW3Ledgers.CFG_ZERO_BALANCE_ACCOUNT + ") is " + (acct == null ? "not set" : acct + (a == null ? " which does not exist" : " which is a reconciliation account")) + "."); return lines; }
        String cur = currencies.iterator().next();
        String lineCur = cur.equals(co.localCurrency()) ? null : cur;
        List<Draft.DraftLine> out = new ArrayList<>(lines);
        for (var e : net.entrySet()) {
            long v = e.getValue()[0];
            if (v == 0) continue;
            String label = dims.get(e.getKey()) == null ? "no profit centre" : "profit centre " + dims.get(e.getKey()).profitCentre() + (dims.get(e.getKey()).segment() == null ? "" : ", segment " + dims.get(e.getKey()).segment());
            out.add(new Draft.DraftLine(acct, v < 0 ? -v : 0L, v > 0 ? v : 0L, "Zero balancing, " + label, lineCur, null, null, dims.get(e.getKey())));
        }
        return out;
    }

    private boolean allowed(Rule rule, Set<Kind> byType, Kind k) { return !FiLedgerDims.FORBIDDEN.equals(status(rule, byType, k)); }

    private LineDimensions fill(LineDimensions x, Kind k, String value, Rule rule, Set<Kind> byType) {
        if (value == null || value.isBlank() || LineDimensions.value(x, k) != null || !allowed(rule, byType, k)) return x;
        return LineDimensions.with(x, k, value);
    }

    /** "" when the value is usable, else the reason (fails closed when no provider serves the kind). */
    private String checkMaster(String company, Kind k, String code, LocalDate date) {
        LedgerDimensionProvider p = providerFor(k);
        if (p == null) return k.label() + " " + code + " cannot be checked: no master data provider serves " + k.label().toLowerCase() + "s (the dimension is refused, not accepted unchecked).";
        LedgerDimensionProvider.Check c = p.check(company, k, code, date);
        if (c == null) return k.label() + " " + code + " cannot be checked.";
        if (!c.exists()) return c.message() != null ? c.message() : k.label() + " " + code + " does not exist.";
        if (!c.active()) return c.message() != null ? c.message() : k.label() + " " + code + " is not active on " + date + ".";
        if (c.locked()) return c.message() != null ? c.message() : k.label() + " " + code + " is locked for posting.";
        return "";
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
