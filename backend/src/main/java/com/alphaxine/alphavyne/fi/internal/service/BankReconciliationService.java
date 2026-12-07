package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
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

    public BankReconciliationService(RecordStores stores, ConfigApi config, OrgDirectory org) { this.stores = stores; this.config = config; this.org = org; }

    /** A posted document that moved the bank account and can be matched to a statement line. Amount is signed: positive = money in. */
    public record BookItem(String key, String kind, String number, String party, long amount, LocalDate date, String text) {}

    private RecordStore store() { return stores.of("fi"); }

    // ---- document hooks -------------------------------------------------------------------------------------------------------------

    Doc beforeSave(Doc d) {
        if (org.companyCurrency(d.companyCode()).isEmpty()) throw new PlatformException.Invalid("Company code " + d.companyCode() + " is not set up in Finance.");
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "import" -> importStatement(d);
            case "automatch" -> autoMatch(d);
            case "match" -> manualMatch(d, (int) Data.lng(params, "line"), Data.str(params, "item"), by);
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
            for (Map<String, Object> l : lines(o)) if ("MATCHED".equals(l.get("status"))) used.add(String.valueOf(l.get("item")));
        }
        return used;
    }

    private static boolean taken(String key, Set<String> used) { return used.stream().anyMatch(u -> overlaps(key, u)); }

    // ---- matching ---------------------------------------------------------------------------------------------------------------

    private Doc autoMatch(Doc d) {
        long days = config.number(FiConfigKeys.BANK_MATCH_DAYS, d.companyCode());
        List<BookItem> book = bookItems(d.companyCode(), d.currency());
        Set<String> used = used(d.companyCode(), d.number());
        List<Map<String, Object>> ls = lines(d);
        for (Map<String, Object> l : ls) if ("MATCHED".equals(l.get("status"))) used.add(String.valueOf(l.get("item")));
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
        return d.put("stmtLines", ls).put("lastAutoMatch", Data.mapOf("matched", matched, "ambiguous", ambiguous, "toleranceDays", days));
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
        for (Map<String, Object> x : ls) if ("MATCHED".equals(x.get("status"))) used.add(String.valueOf(x.get("item")));
        BookItem b = bookItems(d.companyCode(), d.currency()).stream().filter(x -> x.key().equals(key)).findFirst()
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
        l.put("status", "OPEN"); l.remove("item"); l.remove("rule"); l.remove("matchedBy"); l.remove("reason");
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
