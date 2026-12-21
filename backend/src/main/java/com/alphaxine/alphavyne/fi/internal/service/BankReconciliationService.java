package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * FI-005: bank statement import and reconciliation. A statement is imported from the bank-neutral CSV layout {@code date,reference,description,amount}
 * (amount signed in major units, positive = money in). The bank formats MT940, BAI2 and Open Banking are bank-facing and not implemented (approval A-28).
 * Lines are matched with the book side that Finance already holds: posted customer receipts (money in) and posted payment runs (money out, per vendor
 * or as the whole run). Nothing is posted by reconciliation; a line that has no book document is parked with a reason for manual follow-up.
 * Matching is rule-based (reference text first, then exact amount within a date tolerance); an ambiguous line is never auto-matched.
 */
@Service
public class BankReconciliationService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final OrgDirectory org;

    private final com.alphaxine.alphavyne.fi.internal.store.LedgerStore ledger;

    public BankReconciliationService(RecordStores stores, ConfigApi config, OrgDirectory org) { this(stores, config, org, null); }

    @org.springframework.beans.factory.annotation.Autowired
    public BankReconciliationService(RecordStores stores, ConfigApi config, OrgDirectory org, com.alphaxine.alphavyne.fi.internal.store.LedgerStore ledger) { this.stores = stores; this.config = config; this.org = org; this.ledger = ledger; }

    /** A posted document that moved the bank account and can be matched to a statement line. Amount is signed: positive = money in. */
    public record BookItem(String key, String kind, String number, String party, long amount, LocalDate date, String text) {}

    private RecordStore store() { return stores.of("fi"); }

    // ---- document hooks -------------------------------------------------------------------------------------------------------------

    Doc beforeSave(Doc d) {
        if (org.companyCurrency(d.companyCode()).isEmpty()) throw new PlatformException.Invalid("Company code " + d.companyCode() + " is not set up in Finance.");
        if (config.bool(FiA1.CFG_BANK_REQUIRE_MASTER, "*")) {
            String gl = Data.str(d.data(), "bankAccount");
            Doc master = store().list(RecordStore.Query.of("ref." + FiA1.BANK_ACCOUNT).status("ACTIVE").limit(2000)).stream()
                    .filter(m -> d.companyCode().equals(Data.str(m.data(), "companyCode")) && gl != null && gl.equals(Data.str(m.data(), "glAccount"))).findFirst().orElse(null);
            if (master == null) throw new PlatformException.Invalid("Account " + gl + " is not a bank account of company " + d.companyCode() + " in the bank account master (Finance, Bank accounts); fi.bank.require_master is on.");
            if (!d.currency().equals(Data.str(master.data(), "currency"))) throw new PlatformException.Invalid("The statement is in " + d.currency() + " but bank account " + master.number() + " is in " + Data.str(master.data(), "currency") + ".");
        }
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "import" -> importStatement(d);
            case "automatch" -> autoMatch(d);
            case "match" -> manualMatch(d, (int) Data.lng(params, "line"), Data.str(params, "item"), by);
            case "clear" -> clearItems(d, (int) Data.lng(params, "line"), Data.str(params, "items"), by);
            case "unmatch" -> unmatch(d, (int) Data.lng(params, "line"));
            case "park" -> park(d, (int) Data.lng(params, "line"), Data.str(params, "reason"), by);
            case "reconcile" -> reconcile(d);
            default -> d;
        };
    }

    // ---- import --------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> lines(Doc d) {
        Object o = d.data().get("stmtLines");
        List<Map<String, Object>> out = new ArrayList<>();
        if (o instanceof List<?> l) for (Object x : l) out.add(new LinkedHashMap<>((Map<String, Object>) x));
        return out;
    }

    static String lineKey(Map<String, Object> l) { return l.get("date") + "|" + l.get("reference") + "|" + l.get("description") + "|" + l.get("amount"); }

    private Doc importStatement(Doc d) {
        String text = Data.str(d.data(), "statementText");
        if (text == null) throw new PlatformException.Invalid("Paste the statement lines (date,reference,description,amount).");
        String head = text.stripLeading();
        if (head.startsWith(":20:") || head.startsWith("{1:") || head.startsWith("<?xml") || head.startsWith("<Document") || head.startsWith("01,")) {
            throw new PlatformException.Invalid("This looks like an MT940, BAI2 or CAMT.053 file. The pilot imports only the bank-neutral CSV (date,reference,description,amount); an MT940 parser is a Phase 1.5 item (approval A-28).");
        }
        List<Map<String, Object>> parsed = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int n = 0;
        for (String raw : text.split("\\R")) {
            String row = raw.trim();
            if (row.isEmpty() || row.toLowerCase(Locale.ROOT).startsWith("date,")) continue;
            n++;
            int c1 = row.indexOf(','), c2 = c1 < 0 ? -1 : row.indexOf(',', c1 + 1), c3 = row.lastIndexOf(',');
            if (c1 < 0 || c2 < 0 || c3 <= c2) { errors.add("Line " + n + ": expected date,reference,description,amount."); continue; }
            try {
                LocalDate date = LocalDate.parse(row.substring(0, c1).trim());
                long amount = new BigDecimal(row.substring(c3 + 1).trim()).movePointRight(2).longValueExact();
                if (amount == 0) { errors.add("Line " + n + ": the amount is zero."); continue; }
                parsed.add(Data.mapOf("n", (long) n, "date", date.toString(), "reference", row.substring(c1 + 1, c2).trim(), "description", row.substring(c2 + 1, c3).trim(),
                        "amount", amount, "status", "OPEN"));
            } catch (DateTimeParseException e) { errors.add("Line " + n + ": the date must be YYYY-MM-DD.");
            } catch (RuntimeException e) { errors.add("Line " + n + ": the amount must be a number with at most 2 decimals."); }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid("The statement was not imported: " + String.join(" ", errors));
        if (parsed.isEmpty()) throw new PlatformException.Invalid("The statement has no lines.");
        long opening = Data.lng(d.data(), "openingBalance"), closing = Data.lng(d.data(), "closingBalance");
        long sum = parsed.stream().mapToLong(l -> (Long) l.get("amount")).sum();
        if (opening + sum != closing) throw new PlatformException.Invalid("The statement does not add up: opening " + opening + " plus lines " + sum + " is " + (opening + sum) + ", the closing balance says " + closing + " (minor units).");
        String account = Data.str(d.data(), "bankAccount");
        Doc last = null;
        for (Doc o : store().list(RecordStore.Query.of(FiDocTypes.BANKSTMT).company(d.companyCode()).limit(500))) {
            if (o.number().equals(d.number()) || "DRAFT".equals(o.status()) || "CANCELLED".equals(o.status()) || !account.equals(Data.str(o.data(), "bankAccount"))) continue;
            Set<String> seen = new LinkedHashSet<>();
            lines(o).forEach(l -> seen.add(lineKey(l)));
            for (Map<String, Object> l : parsed) if (seen.contains(lineKey(l))) throw new PlatformException.Conflict("Line " + l.get("n") + " (" + l.get("date") + ", " + l.get("reference") + ") is already on statement " + o.number() + "; the same statement may not be imported twice.");
            if (last == null || (o.docDate() != null && last.docDate() != null && o.docDate().isAfter(last.docDate()))) last = o;
        }
        if (last != null && d.docDate() != null && last.docDate() != null && last.docDate().isBefore(d.docDate()) && Data.lng(last.data(), "closingBalance") != opening)
            throw new PlatformException.Conflict("The opening balance " + opening + " does not continue from statement " + last.number() + " (closing balance " + Data.lng(last.data(), "closingBalance") + "); a statement is missing or a figure is wrong.");
        return d.put("stmtLines", parsed).put("lineCount", (long) parsed.size()).put("netMovement", sum);
    }

    // ---- book side ---------------------------------------------------------------------------------------------------------------

    /** Every posted receipt and payment-run payment of the company in the currency, whether or not it is on a statement yet. */
    public List<BookItem> bookItems(String company, String currency) {
        List<BookItem> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(FiDocTypes.CUSTRECEIPT).company(company).status("POSTED").limit(1000)))
            if (currency == null || currency.equals(r.currency()))
                out.add(new BookItem("CUSTRECEIPT:" + r.number(), "CUSTRECEIPT", r.number(), r.partnerId(), Data.lng(r.data(), "amount"), r.docDate(),
                        r.number() + " " + nz(Data.str(r.data(), "bankReference")) + " " + nz(Data.str(r.data(), "fiNumber"))));
        for (Doc run : store().list(RecordStore.Query.of(FiDocTypes.PAYRUN).company(company).status("POSTED").limit(1000))) {
            if (currency != null && !currency.equals(run.currency())) continue;
            LocalDate date = run.docDate();
            if (run.data().get("paid") instanceof List<?> paid) {
                for (Object o : paid) {
                    @SuppressWarnings("unchecked") Map<String, Object> p = (Map<String, Object>) o;
                    out.add(new BookItem("PAYRUN:" + run.number() + "/" + Data.str(p, "vendor"), "PAYRUN", run.number(), Data.str(p, "vendor"), -Data.lng(p, "amount"), date,
                            run.number() + " " + Data.str(p, "vendor") + " " + nz(Data.str(p, "fiNumber"))));
                }
            }
            out.add(new BookItem("PAYRUN:" + run.number(), "PAYRUN", run.number(), "(whole run)", -Data.lng(run.data(), "totalPaid"), date, run.number()));
        }
        return out;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static boolean overlaps(String a, String b) { return a.equals(b) || a.startsWith(b + "/") || b.startsWith(a + "/"); }

    /** Keys of book items already matched on any other statement of the company. */
    private Set<String> used(String company, String exceptNumber) {
        Set<String> used = new LinkedHashSet<>();
        for (Doc o : store().list(RecordStore.Query.of(FiDocTypes.BANKSTMT).company(company).limit(500))) {
            if (o.number().equals(exceptNumber)) continue;
            for (Map<String, Object> l : lines(o)) if ("MATCHED".equals(l.get("status"))) addItems(used, l);
        }
        return used;
    }

    private static void addItems(Set<String> used, Map<String, Object> l) {
        used.add(String.valueOf(l.get("item")));
        if (l.get("items") instanceof List<?> many) for (Object k : many) used.add(String.valueOf(k));
    }

    private static boolean taken(String key, Set<String> used) { return used.stream().anyMatch(u -> overlaps(key, u)); }

    // ---- matching ---------------------------------------------------------------------------------------------------------------

    private Doc autoMatch(Doc d) {
        long days = config.number(FiConfigKeys.BANK_MATCH_DAYS, d.companyCode());
        List<BookItem> book = bookItems(d.companyCode(), d.currency());
        Set<String> used = used(d.companyCode(), d.number());
        List<Map<String, Object>> ls = lines(d);
        for (Map<String, Object> l : ls) if ("MATCHED".equals(l.get("status"))) addItems(used, l);
        long matched = 0, ambiguous = 0;
        for (Map<String, Object> l : ls) {
            if (!"OPEN".equals(l.get("status"))) continue;
            long amount = Data.lng(l, "amount");
            LocalDate date = LocalDate.parse(Data.str(l, "date"));
            String hay = (Data.str(l, "reference") + " " + Data.str(l, "description")).toLowerCase(Locale.ROOT);
            List<BookItem> cands = book.stream().filter(b -> b.amount() == amount && !taken(b.key(), used) && Math.abs(ChronoUnit.DAYS.between(b.date(), date)) <= days).toList();
            List<BookItem> byRef = cands.stream().filter(b -> hay.contains(b.number().toLowerCase(Locale.ROOT)) || (b.party() != null && b.party().length() > 3 && hay.contains(b.party().toLowerCase(Locale.ROOT)))).toList();
            // vendor-level and whole-run candidates of one run both carry the run number; the more specific (per vendor) wins when it is unique
            List<BookItem> pick = byRef.size() == 1 ? byRef : byRef.isEmpty() ? collapse(cands, hay) : collapse(byRef, hay);
            String rule = byRef.size() == 1 ? "REFERENCE" : "AMOUNT_DATE";
            if (pick.size() == 1) {
                BookItem b = pick.get(0);
                l.put("status", "MATCHED"); l.put("item", b.key()); l.put("rule", rule); l.put("matchedBy", "auto");
                l.remove("hint"); used.add(b.key()); matched++;
            } else if (pick.size() > 1 || byRef.size() > 1) {
                l.put("hint", "Ambiguous: " + Math.max(pick.size(), byRef.size()) + " book documents fit; choose one by hand."); ambiguous++;
            } else l.put("hint", "No posted receipt or payment with this amount near " + date + ".");
        }
        long glMatched = config.bool(FiW1.CFG_BANK_GL_ITEMS, d.companyCode()) ? glItemMatching(d, ls, used, days) : 0;
        long ruled = config.bool(FiA1.CFG_BANK_EXTENDED, "*") ? extendedMatching(d, ls, days) : 0;
        Doc out = d.put("stmtLines", ls).put("lastAutoMatch", Data.mapOf("matched", matched, "ambiguous", ambiguous, "toleranceDays", days, "parkedByRule", ruled));
        return glMatched == 0 ? out : out.put("lastAutoMatch", Data.mapOf("matched", matched, "ambiguous", ambiguous, "toleranceDays", days, "parkedByRule", ruled, "matchedToGlItems", glMatched));
    }

    /**
     * FI-095, behind fi.bank.extended_matching: lines still open after the document matching are checked against the customer's matching rules (text in the description, direction) and against the
     * other bank accounts of the company (an own transfer shows as an equal and opposite line within the tolerance). A hit PARKS the line with the rule's reason and category; nothing is matched
     * to a document and nothing is ever posted, so the books are exactly what they were.
     */
    private long extendedMatching(Doc d, List<Map<String, Object>> ls, long days) {
        List<Doc> rules = store().list(RecordStore.Query.of("ref." + FiA1.BANK_MATCH_RULE).status("ACTIVE").limit(1000));
        List<Doc> others = new ArrayList<>();
        for (Doc o : store().list(RecordStore.Query.of(FiDocTypes.BANKSTMT).company(d.companyCode()).limit(500)))
            if (!o.number().equals(d.number()) && !"DRAFT".equals(o.status()) && !"CANCELLED".equals(o.status()) && !Data.str(d.data(), "bankAccount").equals(Data.str(o.data(), "bankAccount"))) others.add(o);
        long parked = 0;
        for (Map<String, Object> l : ls) {
            if (!"OPEN".equals(l.get("status"))) continue;
            long amount = Data.lng(l, "amount");
            LocalDate date = LocalDate.parse(Data.str(l, "date"));
            String hay = (Data.str(l, "reference") + " " + Data.str(l, "description")).toLowerCase(Locale.ROOT);
            String parkReason = null;
            for (Doc o : others) {
                for (Map<String, Object> x : lines(o))
                    if (Data.lng(x, "amount") == -amount && Math.abs(ChronoUnit.DAYS.between(LocalDate.parse(Data.str(x, "date")), date)) <= days) { parkReason = "Own transfer: the opposite line is on statement " + o.number() + " (bank account " + Data.str(o.data(), "bankAccount") + ", line " + x.get("n") + ")."; break; }
                if (parkReason != null) break;
            }
            if (parkReason == null) for (Doc r : rules) {
                String dir = Data.str(r.data(), "direction") == null ? "ANY" : Data.str(r.data(), "direction");
                if (("IN".equals(dir) && amount < 0) || ("OUT".equals(dir) && amount > 0)) continue;
                if (hay.contains(Data.str(r.data(), "contains").toLowerCase(Locale.ROOT))) { parkReason = Data.str(r.data(), "reason") + " [" + Data.str(r.data(), "category") + ", rule " + r.number() + "]"; break; }
            }
            if (parkReason != null) { l.put("status", "PARKED"); l.put("reason", parkReason); l.put("matchedBy", "rule"); l.remove("hint"); parked++; }
        }
        return parked;
    }


    // ---- FI-095: clearing against G/L items --------------------------------------------------------------------------------------------

    /** The G/L postings on the statement's bank account that neither a receipt nor a payment run explains, signed (debit minus credit, money in positive). Empty unless fi.bank.gl_item_matching is on. Reads only. */
    public List<BookItem> glItems(String company, String bankAccount, String currency) {
        List<BookItem> out = new ArrayList<>();
        if (ledger == null || bankAccount == null || !config.bool(FiW1.CFG_BANK_GL_ITEMS, company)) return out;
        Set<String> explained = new LinkedHashSet<>();
        for (Doc r : store().list(RecordStore.Query.of(FiDocTypes.CUSTRECEIPT).company(company).status("POSTED").limit(5000))) if (Data.str(r.data(), "fiNumber") != null) explained.add(Data.str(r.data(), "fiNumber"));
        for (Doc run : store().list(RecordStore.Query.of(FiDocTypes.PAYRUN).company(company).status("POSTED").limit(5000))) {
            if (Data.str(run.data(), "fiNumber") != null) explained.add(Data.str(run.data(), "fiNumber"));
            if (run.data().get("paid") instanceof List<?> paid) for (Object o : paid) { @SuppressWarnings("unchecked") Map<String, Object> p = (Map<String, Object>) o; if (Data.str(p, "fiNumber") != null) explained.add(Data.str(p, "fiNumber")); }
        }
        Map<String, String> reversals = ledger.reversals(company);
        for (String n : new ArrayList<>(explained)) if (reversals.get(n) != null) explained.add(reversals.get(n));
        for (var e : ledger.entries(company)) {
            if (explained.contains(e.number()) || (currency != null && !currency.equals(e.localCurrency()))) continue;
            int i = 0;
            for (var l : e.lines()) {
                i++;
                if (!bankAccount.equals(l.account())) continue;
                long amt = l.debit() - l.credit();
                if (amt == 0) continue;
                out.add(new BookItem("GL:" + e.number() + "#" + i, "GL", e.number(), l.partner(), amt, e.date(), nz(e.narration()) + " " + nz(e.reference()) + " " + nz(l.memo())));
            }
        }
        return out;
    }

    /** Book items a statement line can be matched to: receipts and payments, plus the unexplained G/L postings of the bank account when the switch is on. */
    List<BookItem> allItems(Doc d) {
        List<BookItem> all = new ArrayList<>(bookItems(d.companyCode(), d.currency()));
        all.addAll(glItems(d.companyCode(), Data.str(d.data(), "bankAccount"), d.currency()));
        return all;
    }

    private static boolean mentions(String hay, BookItem b) {
        if (hay.contains(b.number().toLowerCase(Locale.ROOT))) return true;
        for (String t : b.text().toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) if (t.length() >= 6 && hay.contains(t)) return true;
        return false;
    }

    /**
     * Lines still open after the document matching are matched to G/L postings of the bank account: one posting of the same amount within the date tolerance when it is the only one (or the only one the line text
     * names), else a group of postings that the text names and that add up to the line. Ambiguity is never resolved by guessing. Nothing is posted.
     */
    private long glItemMatching(Doc d, List<Map<String, Object>> ls, Set<String> used, long days) {
        List<BookItem> gl = glItems(d.companyCode(), Data.str(d.data(), "bankAccount"), d.currency());
        long n = 0;
        for (Map<String, Object> l : ls) {
            if (!"OPEN".equals(l.get("status"))) continue;
            long amount = Data.lng(l, "amount");
            LocalDate date = LocalDate.parse(Data.str(l, "date"));
            String hay = (Data.str(l, "reference") + " " + Data.str(l, "description")).toLowerCase(Locale.ROOT);
            List<BookItem> near = gl.stream().filter(b -> !taken(b.key(), used) && Math.abs(ChronoUnit.DAYS.between(b.date(), date)) <= days).toList();
            List<BookItem> same = near.stream().filter(b -> b.amount() == amount).toList();
            List<BookItem> named = same.stream().filter(b -> mentions(hay, b)).toList();
            List<BookItem> pick = named.size() == 1 ? named : named.isEmpty() ? same : List.of();
            if (pick.size() == 1) {
                l.put("status", "MATCHED"); l.put("item", pick.get(0).key()); l.put("rule", named.size() == 1 ? "GL_REFERENCE" : "GL_AMOUNT_DATE"); l.put("matchedBy", "auto"); l.remove("hint");
                used.add(pick.get(0).key()); n++; continue;
            }
            if (same.size() > 1) { l.put("hint", "Ambiguous: " + same.size() + " G/L postings of the bank account fit; choose one by hand."); continue; }
            List<BookItem> group = near.stream().filter(b -> mentions(hay, b)).toList();
            if (group.size() >= 2 && group.size() <= 8) {
                List<BookItem> found = null; int hits = 0;
                for (int mask = 1; mask < (1 << group.size()); mask++) {
                    if (Integer.bitCount(mask) < 2) continue;
                    long sum = 0;
                    for (int i = 0; i < group.size(); i++) if ((mask & (1 << i)) != 0) sum += group.get(i).amount();
                    if (sum == amount) { hits++; found = new ArrayList<>(); for (int i = 0; i < group.size(); i++) if ((mask & (1 << i)) != 0) found.add(group.get(i)); }
                }
                if (hits == 1) {
                    List<String> keys = found.stream().map(BookItem::key).toList();
                    l.put("status", "MATCHED"); l.put("item", keys.get(0)); l.put("items", keys); l.put("rule", "GL_GROUP"); l.put("matchedBy", "auto"); l.remove("hint");
                    used.addAll(keys); n++;
                } else if (hits > 1) l.put("hint", "Ambiguous: " + hits + " groups of G/L postings add up to this line; clear it by hand.");
            }
        }
        return n;
    }

    /** Clears one statement line against several book items at once (a lump sum for several postings); the items must add up exactly to the line and none may be matched elsewhere. */
    private Doc clearItems(Doc d, int n, String items, Principal by) {
        if (items == null || items.isBlank()) throw new PlatformException.Invalid("Give the book items, separated by commas, for example GL:JV/26-27/000004#2,GL:JV/26-27/000005#1.");
        List<String> keys = new ArrayList<>();
        for (String k : items.split(",")) if (!k.isBlank() && !keys.contains(k.trim())) keys.add(k.trim());
        List<Map<String, Object>> ls = lines(d);
        Map<String, Object> l = line(ls, n);
        if (!"OPEN".equals(l.get("status"))) throw new PlatformException.Conflict("Line " + n + " is already " + l.get("status") + "; unmatch it first.");
        Set<String> used = used(d.companyCode(), d.number());
        for (Map<String, Object> x : ls) if ("MATCHED".equals(x.get("status"))) addItems(used, x);
        List<BookItem> all = allItems(d);
        long sum = 0;
        for (String k : keys) {
            BookItem b = all.stream().filter(x -> x.key().equals(k)).findFirst().orElseThrow(() -> new PlatformException.Invalid(k + " is not a posted receipt, payment or (with fi.bank.gl_item_matching on) an unexplained G/L posting of the bank account."));
            if (taken(k, used)) throw new PlatformException.Conflict(k + " is already matched to another statement line.");
            sum += b.amount();
        }
        if (sum != Data.lng(l, "amount")) throw new PlatformException.Invalid("The items add up to " + sum + " but the statement line is " + Data.lng(l, "amount") + " (minor units). Clear what adds up and park the rest with a reason.");
        l.put("status", "MATCHED"); l.put("item", keys.get(0)); if (keys.size() > 1) l.put("items", keys); l.put("rule", "MANUAL_GROUP"); l.put("matchedBy", by.username()); l.remove("hint");
        return d.put("stmtLines", ls);
    }

    /** G/L postings of a statement's bank account not on any statement line yet (the book side of the reconciliation that no receipt or payment run explains). */
    public List<Map<String, Object>> glOutstanding(String company, String bankAccount) {
        String currency = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        Set<String> used = used(company, null);
        List<Map<String, Object>> out = new ArrayList<>();
        for (BookItem b : glItems(company, bankAccount, currency)) if (!taken(b.key(), used)) out.add(Data.mapOf("item", b.key(), "entry", b.number(), "amount", b.amount(), "date", String.valueOf(b.date()), "text", b.text().trim()));
        return out;
    }

    /** A run and its vendor payments are two views of the same money: when every candidate overlaps, take the vendor payment if the text names the vendor, else the whole run. */
    private static List<BookItem> collapse(List<BookItem> c, String hay) {
        if (c.size() < 2) return c;
        String run = c.get(0).key().split("/")[0];
        if (!c.stream().allMatch(b -> b.key().equals(run) || b.key().startsWith(run + "/"))) return c;
        List<BookItem> vendor = c.stream().filter(b -> b.key().contains("/") && hay.contains(b.party().toLowerCase(Locale.ROOT))).toList();
        if (vendor.size() == 1) return vendor;
        List<BookItem> whole = c.stream().filter(b -> !b.key().contains("/")).toList();
        return whole.size() == 1 ? whole : c;
    }

    private static Map<String, Object> line(List<Map<String, Object>> ls, int n) {
        return ls.stream().filter(l -> Data.lng(l, "n") == n).findFirst().orElseThrow(() -> new PlatformException.Invalid("The statement has no line " + n + "."));
    }

    private Doc manualMatch(Doc d, int n, String key, Principal by) {
        if (key == null) throw new PlatformException.Invalid("Give the book item, for example CUSTRECEIPT:CR-000001.");
        List<Map<String, Object>> ls = lines(d);
        Map<String, Object> l = line(ls, n);
        if (!"OPEN".equals(l.get("status"))) throw new PlatformException.Conflict("Line " + n + " is already " + l.get("status") + "; unmatch it first.");
        Set<String> used = used(d.companyCode(), d.number());
        for (Map<String, Object> x : ls) if ("MATCHED".equals(x.get("status"))) addItems(used, x);
        BookItem b = allItems(d).stream().filter(x -> x.key().equals(key)).findFirst()
                .orElseThrow(() -> new PlatformException.Invalid(key + " is not a posted receipt or payment of company " + d.companyCode() + " in " + d.currency() + "."));
        if (taken(key, used)) throw new PlatformException.Conflict(key + " is already matched to another statement line.");
        if (b.amount() != Data.lng(l, "amount")) throw new PlatformException.Invalid("The amounts differ: statement line " + Data.lng(l, "amount") + ", book document " + b.amount() + " (minor units). Park the line instead and explain the difference.");
        l.put("status", "MATCHED"); l.put("item", key); l.put("rule", "MANUAL"); l.put("matchedBy", by.username()); l.remove("hint");
        return d.put("stmtLines", ls);
    }

    private Doc unmatch(Doc d, int n) {
        List<Map<String, Object>> ls = lines(d);
        Map<String, Object> l = line(ls, n);
        if ("OPEN".equals(l.get("status"))) throw new PlatformException.Conflict("Line " + n + " is not matched or parked.");
        l.put("status", "OPEN"); l.remove("item"); l.remove("items"); l.remove("rule"); l.remove("matchedBy"); l.remove("reason");
        return d.put("stmtLines", ls);
    }

    private Doc park(Doc d, int n, String reason, Principal by) {
        if (reason == null) throw new PlatformException.Invalid("A parked line needs a reason (for example: bank charge, to be booked by the accountant).");
        List<Map<String, Object>> ls = lines(d);
        Map<String, Object> l = line(ls, n);
        if (!"OPEN".equals(l.get("status"))) throw new PlatformException.Conflict("Line " + n + " is already " + l.get("status") + "; unmatch it first.");
        l.put("status", "PARKED"); l.put("reason", reason); l.put("matchedBy", by.username());
        return d.put("stmtLines", ls);
    }

    private Doc reconcile(Doc d) {
        List<Map<String, Object>> ls = lines(d);
        long open = ls.stream().filter(l -> "OPEN".equals(l.get("status"))).count();
        if (open > 0) throw new PlatformException.Invalid(open + " statement line(s) are neither matched nor parked.");
        long matched = ls.stream().filter(l -> "MATCHED".equals(l.get("status"))).count(), parked = ls.size() - matched;
        long parkedAmount = ls.stream().filter(l -> "PARKED".equals(l.get("status"))).mapToLong(l -> Data.lng(l, "amount")).sum();
        return d.put("summary", Data.mapOf("matched", matched, "parked", parked, "parkedAmount", parkedAmount));
    }

    // ---- reporting ----------------------------------------------------------------------------------------------------------------

    /** Reconciliation position: posted receipts/payments not on any statement yet, and statement lines still open or parked. */
    public Map<String, Object> position(String company) {
        String currency = org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
        Set<String> used = used(company, null);
        List<Map<String, Object>> outstanding = new ArrayList<>();
        long outIn = 0, outOut = 0;
        for (BookItem b : bookItems(company, currency)) {
            if (taken(b.key(), used)) continue;
            if (b.key().startsWith("PAYRUN:") && b.key().indexOf('/') < 0 && bookItems(company, currency).stream().anyMatch(x -> x.key().startsWith(b.key() + "/"))) continue; // the run is represented by its vendor payments
            outstanding.add(Data.mapOf("item", b.key(), "party", b.party(), "amount", b.amount(), "date", String.valueOf(b.date())));
            if (b.amount() > 0) outIn += b.amount(); else outOut += b.amount();
        }
        List<Map<String, Object>> stmts = new ArrayList<>();
        long openLines = 0, parkedLines = 0, openAmount = 0, parkedAmount = 0;
        for (Doc o : store().list(RecordStore.Query.of(FiDocTypes.BANKSTMT).company(company).limit(500))) {
            if (!"IMPORTED".equals(o.status()) && !"RECONCILED".equals(o.status())) continue;
            long op = 0, pk = 0;
            for (Map<String, Object> l : lines(o)) {
                if ("OPEN".equals(l.get("status"))) { op++; openAmount += Data.lng(l, "amount"); }
                if ("PARKED".equals(l.get("status"))) { pk++; parkedAmount += Data.lng(l, "amount"); }
            }
            openLines += op; parkedLines += pk;
            stmts.add(Data.mapOf("statement", o.number(), "bankAccount", Data.str(o.data(), "bankAccount"), "status", o.status(), "date", String.valueOf(o.docDate()), "open", op, "parked", pk));
        }
        return Data.mapOf("companyCode", company, "currency", currency, "outstandingBookItems", outstanding, "outstandingReceipts", outIn, "outstandingPayments", outOut,
                "statements", stmts, "openLines", openLines, "openAmount", openAmount, "parkedLines", parkedLines, "parkedAmount", parkedAmount);
    }
}
