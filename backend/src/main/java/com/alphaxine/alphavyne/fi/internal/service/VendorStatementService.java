package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * FI-002: vendor-statement reconciliation. The open items on the vendor's statement are compared with our AP items by the vendor's reference (the vendor
 * invoice number is the reference of the posted invoice). Every difference is explained by one category, so the unexplained rest is zero by construction
 * and a non-zero value would mean an error: MATCHED, CLEARED_IN_BOOKS (we already paid, the vendor still shows it), AMOUNT_DIFFERS, NOT_IN_BOOKS (vendor
 * lists a document we do not have) and, on our side, NOT_ON_STATEMENT (we owe an item the vendor does not list). Nothing is posted.
 */
@Service
public class VendorStatementService {
    private final SubledgerService subledger;
    private final OrgDirectory org;

    public VendorStatementService(SubledgerService subledger, OrgDirectory org) { this.subledger = subledger; this.org = org; }

    Doc beforeSave(Doc d) {
        String local = org.companyCurrency(d.companyCode()).orElseThrow(() -> new PlatformException.Invalid("Company code " + d.companyCode() + " is not set up in Finance."));
        if (!local.equals(d.currency())) throw new PlatformException.Invalid("Vendor statements are compared in the company currency " + local + " (foreign-currency items need realised exchange differences, approval A-16).");
        return d;
    }

    Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "compare" -> compare(d);
            case "close" -> d.put("closedBy", by.username());
            default -> d;
        };
    }

    private Doc compare(Doc d) {
        String company = d.companyCode(), vendor = Data.str(d.data(), "vendor");
        List<Map<String, Object>> lines = new ArrayList<>();
        int n = 0;
        for (String raw : Data.str(d.data(), "statementText").split("\\R")) {
            String row = raw.trim();
            if (row.isEmpty() || row.toLowerCase(Locale.ROOT).startsWith("reference,")) continue;
            n++;
            int c1 = row.indexOf(','), c2 = row.lastIndexOf(',');
            if (c1 <= 0 || c2 <= c1) throw new PlatformException.Invalid("Line " + n + ": expected reference,date,amount.");
            try {
                LocalDate.parse(row.substring(c1 + 1, c2).trim());
                lines.add(Data.mapOf("n", (long) n, "reference", row.substring(0, c1).trim(), "date", row.substring(c1 + 1, c2).trim(), "amount", new BigDecimal(row.substring(c2 + 1).trim()).movePointRight(2).longValueExact()));
            } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Line " + n + ": the date must be YYYY-MM-DD.");
            } catch (RuntimeException e) { throw new PlatformException.Invalid("Line " + n + ": the amount must be a number with at most 2 decimals."); }
        }
        if (lines.isEmpty()) throw new PlatformException.Invalid("The statement has no lines.");
        List<OpenItem> all = subledger.openItems(company, "AP", vendor, false);
        Set<String> seen = new HashSet<>();
        for (Map<String, Object> l : lines) if (!seen.add(String.valueOf(l.get("reference")).toLowerCase(Locale.ROOT))) throw new PlatformException.Invalid("Reference " + l.get("reference") + " is listed twice on the statement.");
        Set<String> listed = new HashSet<>();
        long statementTotal = 0, explained = 0, matched = 0, clearedInBooks = 0, differs = 0, notInBooks = 0;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            String ref = String.valueOf(l.get("reference"));
            long amount = Data.lng(l, "amount");
            statementTotal += amount;
            List<OpenItem> found = all.stream().filter(i -> ref.equalsIgnoreCase(subledger.entryReference(company, i.entryNumber()).orElse(null))).toList();
            Map<String, Object> r = Data.mapOf("n", l.get("n"), "reference", ref, "date", l.get("date"), "statementAmount", amount);
            if (found.isEmpty()) { r.put("result", "NOT_IN_BOOKS"); r.put("difference", amount); explained += amount; notInBooks++; }
            else {
                long book = found.stream().mapToLong(OpenItem::residualTxn).sum();
                found.forEach(i -> listed.add(i.entryNumber()));
                r.put("bookAmount", book); r.put("fiDocument", found.get(0).entryNumber());
                if (book == amount) { r.put("result", "MATCHED"); matched++; }
                else if (book == 0) { r.put("result", "CLEARED_IN_BOOKS"); r.put("difference", amount); explained += amount; clearedInBooks++; }
                else { r.put("result", "AMOUNT_DIFFERS"); r.put("difference", amount - book); explained += amount - book; differs++; }
            }
            out.add(r);
        }
        List<Map<String, Object>> notOnStatement = new ArrayList<>();
        long bookTotal = 0;
        for (OpenItem i : all) {
            if (i.residualTxn() == 0) continue;
            bookTotal += i.residualTxn();
            if (listed.contains(i.entryNumber())) continue;
            notOnStatement.add(Data.mapOf("fiDocument", i.entryNumber(), "reference", subledger.entryReference(company, i.entryNumber()).orElse(""), "date", String.valueOf(i.itemDate()), "bookAmount", i.residualTxn()));
            explained -= i.residualTxn();
        }
        long difference = statementTotal - bookTotal;
        return d.put("results", out).put("notOnStatement", notOnStatement)
                .put("summary", Data.mapOf("statementTotal", statementTotal, "bookOpenTotal", bookTotal, "difference", difference, "unexplained", difference - explained,
                        "matched", matched, "clearedInBooks", clearedInBooks, "amountDiffers", differs, "notInBooks", notInBooks, "notOnStatement", (long) notOnStatement.size()));
    }
}
