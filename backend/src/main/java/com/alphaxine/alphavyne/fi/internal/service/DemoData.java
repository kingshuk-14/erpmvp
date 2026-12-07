package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import java.time.LocalDate;
import java.util.List;

/** Demo company postings for FY 2026-27 (all amounts in rupees here, converted to paise). */
public final class DemoData {
    private DemoData() {}

    private static Draft.DraftLine dr(String account, long rupees, String memo) {
        return new Draft.DraftLine(account, rupees * 100, 0L, memo);
    }

    private static Draft.DraftLine cr(String account, long rupees, String memo) {
        return new Draft.DraftLine(account, 0L, rupees * 100, memo);
    }

    private static Draft d(String company, String date, EntryType type, EntryScope scope, String narration, String ref,
                           Draft.DraftLine... lines) {
        return new Draft(company, LocalDate.parse(date), type, scope, narration, ref, List.of(lines), null);
    }

    private static Draft.DraftLine p(Draft.DraftLine l, String partner) { return l.withPartner(partner); }

    /**
     * @param customer business-partner number of a demo customer (AR lines); @param vendor business-partner number of a demo vendor (AP lines).
     * Lines on the receivable / payable reconciliation accounts carry the partner, so they create open items.
     */
    public static List<Draft> entries(String company, String customer, String vendor) {
        String c = company;
        return List.of(
            d(c, "2026-04-01", EntryType.OPENING, EntryScope.ALL, "Equity share capital introduced", "BRD-001",
                dr("160200", 10_000_000, ""), cr("310100", 10_000_000, "")),
            d(c, "2026-04-10", EntryType.STANDARD, EntryScope.ALL, "Purchase of CNC machine incl. 18% GST (CGST+SGST)", "INV/MC/0412",
                dr("110100", 2_500_000, ""), dr("170100", 225_000, "CGST 9%"), dr("170200", 225_000, "SGST 9%"),
                cr("160200", 2_950_000, "")),
            d(c, "2026-05-05", EntryType.STANDARD, EntryScope.ALL, "Raw material purchase on credit incl. GST", "PO-1001",
                dr("510100", 400_000, ""), dr("170100", 36_000, ""), dr("170200", 36_000, ""), p(cr("220100", 472_000, ""), vendor)),
            d(c, "2026-06-15", EntryType.STANDARD, EntryScope.ALL, "Credit sale of goods incl. GST", "SI/26-27/0001",
                p(dr("150100", 1_180_000, ""), customer), cr("410100", 1_000_000, ""), cr("230100", 90_000, "CGST 9%"),
                cr("230200", 90_000, "SGST 9%")),
            d(c, "2026-06-30", EntryType.STANDARD, EntryScope.ALL, "Salaries for Q1", "PAY-Q1",
                dr("520100", 300_000, ""), cr("160200", 300_000, "")),
            d(c, "2026-07-20", EntryType.STANDARD, EntryScope.ALL, "Receipt from customer against SI/26-27/0001", "RCPT-0001",
                dr("160200", 1_180_000, ""), p(cr("150100", 1_180_000, ""), customer)),
            d(c, "2026-08-10", EntryType.STANDARD, EntryScope.ALL, "Payment to vendor against PO-1001", "PAY-0001",
                p(dr("220100", 472_000, ""), vendor), cr("160200", 472_000, "")),
            d(c, "2026-08-31", EntryType.STANDARD, EntryScope.ALL, "Research and development spend", "RND-AUG",
                dr("550300", 500_000, ""), cr("160200", 500_000, "")),
            d(c, "2026-09-30", EntryType.ADJUSTING, EntryScope.IND_AS,
                "Ind AS 38: capitalise development-phase cost (US GAAP ASC 730 expenses it)", "GAAP-DIFF-01",
                dr("120200", 500_000, ""), cr("550300", 500_000, "")),
            d(c, "2026-09-30", EntryType.ADJUSTING, EntryScope.ALL, "Depreciation on plant and machinery – H1", "DEP-H1",
                dr("540100", 125_000, ""), cr("110900", 125_000, "")),
            d(c, "2026-11-10", EntryType.STANDARD, EntryScope.ALL, "Credit sale of goods incl. GST", "SI/26-27/0002",
                p(dr("150100", 590_000, ""), customer), cr("410100", 500_000, ""), cr("230100", 45_000, "CGST 9%"),
                cr("230200", 45_000, "SGST 9%")));
    }
}
