package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Printed Finance output (wave B1): customer statement PDF (FI-084), dunning notice PDF (FI-083), journal voucher (FI-151) and income statement / balance sheet PDF (FI-152), and e-mail of the first
 * two through the mail channel (a person presses send; the delivery log keeps the result). Layout only: the numbers are those of the reports they print, the wording of a notice is the configured
 * notice text of its level, and nothing statutory ships (the financial statements carry the same "management information" label as the on-screen reports; the statutory format is approval A-1408).
 * Everything is refused while {@code fi.output.enabled} is off for the company.
 */
@Service
public class FiOutputService {
    public static final String MANAGEMENT_LABEL = "Management information for the chartered accountant to review and sign; not a statutory statement.";
    private final CustomerStatementService statements;
    private final CashApplicationService cash;
    private final ReportService reports;
    private final LedgerStore store;
    private final MasterDataDirectory md;
    private final ConfigApi config;
    private final DocumentMailChannel mail;
    private final EntryChangeHook changes;

    @Autowired
    public FiOutputService(CustomerStatementService statements, CashApplicationService cash, ReportService reports, LedgerStore store, MasterDataDirectory md, ConfigApi config, DocumentMailChannel mail, EntryChangeHook changes) {
        this.statements = statements; this.cash = cash; this.reports = reports; this.store = store; this.md = md; this.config = config; this.mail = mail; this.changes = changes;
    }

    private void require(String company) {
        if (!config.bool(FiB1.CFG_OUTPUT, company)) throw new PlatformException.Invalid("Finance PDF output is switched off for company code " + company + " (fi.output.enabled).");
    }

    private int decimals(String currency) { return md == null || currency == null ? 2 : md.currencyMinorUnits(currency).orElse(2); }

    private static String money(long minor, int dec) { return IndianMoney.group(minor, dec); }

    private PdfBuilder letterhead(String company, String title, String subtitle) {
        String footer = config.string(FiB1.CFG_OUTPUT_FOOTER, company);
        PdfBuilder p = new PdfBuilder(footer == null ? "" : footer);
        double x = PdfBuilder.MARGIN, w = p.usable();
        String name = config.string(FiB1.CFG_OUTPUT_NAME, company);
        p.text(name == null || name.isBlank() ? company : name, x, w, 15, true, Align.LEFT).advance(21);
        String addr = config.string(FiB1.CFG_OUTPUT_ADDRESS, company);
        if (addr != null && !addr.isBlank()) p.paragraph(addr, x, w, 9, false);
        p.advance(6).rule().advance(8);
        p.text(title, x, w, 13, true, Align.CENTER).advance(18);
        if (subtitle != null && !subtitle.isBlank()) p.text(subtitle, x, w, 9, false, Align.CENTER).advance(16);
        return p;
    }

    private String customerBlock(String number) {
        MasterDataDirectory.PartnerCard c = md == null ? null : md.partnerCard(number).orElse(null);
        if (c == null) return "Customer " + number;
        StringBuilder b = new StringBuilder(c.name() == null ? number : c.name()).append(" (").append(number).append(')');
        if (c.address() != null) b.append('\n').append(c.address());
        if (c.city() != null) b.append('\n').append(c.city());
        return b.toString();
    }

    /** FI-084. Account statement of one customer: balance forward, the movements, the open items with days overdue and the ageing. */
    @SuppressWarnings("unchecked")
    public byte[] statementPdf(String company, String customer, LocalDate from, LocalDate to) {
        require(company);
        Map<String, Object> s = statements.statement(company, customer, from, to);
        int dec = decimals((String) s.get("currency"));
        PdfBuilder p = letterhead(company, "Statement of account", (from == null ? "up to " : from + " to ") + to + "  |  amounts in " + s.get("currency"));
        double x = PdfBuilder.MARGIN, w = p.usable();
        p.paragraph(customerBlock(customer), x, w, 10, false);
        p.advance(8);
        p.text("Balance brought forward: " + money((Long) s.get("openingBalance"), dec), x, w, 9, true, Align.LEFT).advance(14);
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> l : (List<Map<String, Object>>) s.get("lines"))
            rows.add(List.of(String.valueOf(l.get("date")), String.valueOf(l.get("document")), String.valueOf(l.get("kind")), money((Long) l.get("amount"), dec), money((Long) l.get("balance"), dec)));
        p.table(List.of(new Col("Date", 70, Align.LEFT), new Col("Document", 150, Align.LEFT), new Col("Type", 60, Align.LEFT), new Col("Amount", 115, Align.RIGHT), new Col("Balance", 120, Align.RIGHT)), rows, 8.5);
        p.advance(8).text("Closing balance: " + money((Long) s.get("closingBalance"), dec), x, w, 9, true, Align.RIGHT).advance(18);
        List<List<String>> open = new ArrayList<>();
        for (Map<String, Object> o : (List<Map<String, Object>>) s.get("openItems"))
            open.add(List.of(String.valueOf(o.get("date")), String.valueOf(o.get("document")), o.get("dueDate") == null ? "" : String.valueOf(o.get("dueDate")), String.valueOf(o.get("daysOverdue")), money((Long) o.get("residual"), dec)));
        p.ensure(40).text("Open items", x, w, 10, true, Align.LEFT).advance(14);
        p.table(List.of(new Col("Date", 70, Align.LEFT), new Col("Document", 150, Align.LEFT), new Col("Due", 70, Align.LEFT), new Col("Days overdue", 80, Align.RIGHT), new Col("Open", 145, Align.RIGHT)), open, 8.5);
        List<String> labels = (List<String>) s.get("buckets");
        List<Long> amounts = (List<Long>) s.get("bucketAmounts");
        List<String> age = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) age.add(labels.get(i) + ": " + money(amounts.get(i), dec));
        p.advance(10).ensure(30).paragraph("Ageing - " + String.join("   ", age), x, w, 8.5, false);
        p.advance(4).paragraph("Overdue: " + money((Long) s.get("overdueAmount"), dec) + "   Open items total: " + money((Long) s.get("openItemsTotal"), dec), x, w, 9, true);
        return p.build();
    }

    /** FI-083. The notice of one customer of a dunning run: the configured wording of its level, the items, fee and interest as recorded (nothing is posted). */
    @SuppressWarnings("unchecked")
    public byte[] dunningPdf(Doc run, String customer) {
        String company = run.companyCode();
        require(company);
        Map<String, Object> n = cash.notice(run, customer);
        PdfBuilder p = letterhead(company, "Payment reminder - level " + n.get("level"), "Run " + run.number() + " of " + run.docDate());
        double x = PdfBuilder.MARGIN, w = p.usable();
        p.paragraph(customerBlock(customer), x, w, 10, false);
        p.advance(8);
        String wording = "";
        if (run.data().get("notices") instanceof List<?> list) for (Object o : list) if (o instanceof Map<?, ?> m && customer.equals(String.valueOf(m.get("customer"))) && m.get("noticeText") != null) wording = String.valueOf(m.get("noticeText")).trim();
        if (!wording.isEmpty()) { p.paragraph(wording, x, w, 9.5, false); p.advance(8); }
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> l : (List<Map<String, Object>>) n.get("lines")) rows.add(List.of(String.valueOf(l.get("document")), String.valueOf(l.get("itemDate")), String.valueOf(l.get("currency")), money((Long) l.get("open"), 2)));
        p.table(List.of(new Col("Document", 200, Align.LEFT), new Col("Item date", 100, Align.LEFT), new Col("Currency", 70, Align.LEFT), new Col("Open", 145, Align.RIGHT)), rows, 8.5);
        long fee = n.get("fee") == null ? 0 : ((Number) n.get("fee")).longValue(), interest = n.get("interest") == null ? 0 : ((Number) n.get("interest")).longValue();
        p.advance(8);
        if (fee > 0) p.paragraph("Fee: " + money(fee, 2), x, w, 9, false);
        if (interest > 0) p.paragraph("Interest: " + money(interest, 2), x, w, 9, false);
        return p.build();
    }

    /** FI-151. The voucher of one posted entry: header, lines with account names, the text and reference as they read now and the log of changes. */
    public byte[] voucherPdf(String company, String number) {
        require(company);
        JournalEntry e = store.findEntry(company, number).orElseThrow(() -> new PlatformException.NotFound("Entry " + number + " not found in company code " + company + "."));
        Map<String, Object> eff = changes.effective(company, number);
        Map<String, Account> accounts = new HashMap<>();
        store.accounts().forEach(a -> accounts.put(a.code(), a));
        int dec = decimals(e.localCurrency());
        PdfBuilder p = letterhead(company, "Journal voucher", number + "  |  posting date " + e.date() + "  |  amounts in " + e.localCurrency());
        double x = PdfBuilder.MARGIN, w = p.usable();
        p.paragraph("Narration: " + eff.get("narration"), x, w, 9.5, false);
        if (eff.get("reference") != null && !String.valueOf(eff.get("reference")).isBlank()) p.paragraph("Reference: " + eff.get("reference"), x, w, 9.5, false);
        p.advance(8);
        List<List<String>> rows = new ArrayList<>();
        long dr = 0, cr = 0;
        for (JournalLine l : e.lines()) {
            Account a = accounts.get(l.account());
            rows.add(List.of(l.account() + (a == null ? "" : " " + a.name()), l.memo() == null ? "" : l.memo(), l.debit() == 0 ? "" : money(l.debit(), dec), l.credit() == 0 ? "" : money(l.credit(), dec)));
            dr += l.debit(); cr += l.credit();
        }
        rows.add(List.of("Total", "", money(dr, dec), money(cr, dec)));
        p.table(List.of(new Col("Account", 190, Align.LEFT), new Col("Memo", 125, Align.LEFT), new Col("Debit", 100, Align.RIGHT), new Col("Credit", 100, Align.RIGHT)), rows, 8.5);
        p.advance(10).paragraph("Posted by " + e.postedBy() + " on " + e.postedAt() + ". Entry type " + e.type() + ", " + e.scope() + ". Chain hash " + e.hash().substring(0, Math.min(16, e.hash().length())) + "...", x, w, 8, false);
        List<Map<String, Object>> log = (List<Map<String, Object>>) eff.get("changes");
        for (Map<String, Object> c : log) p.paragraph("Changed " + c.get("field") + ": " + c.get("oldValue") + " -> " + c.get("newValue") + " (" + c.get("change") + ", " + c.get("reason") + ")", x, w, 8, false);
        return p.build();
    }

    /** FI-152. Income statement and balance sheet of a ledger in the layout of the on-screen reports, labelled as management information. */
    public byte[] financialStatementsPdf(String company, Ledger ledger, LocalDate from, LocalDate to) {
        require(company);
        var is = reports.incomeStatement(company, ledger, from, to);
        var bs = reports.balanceSheet(company, ledger, to);
        int dec = decimals(is.currency());
        PdfBuilder p = letterhead(company, "Financial statements (" + ledger + ")", from + " to " + to + "  |  amounts in " + is.currency());
        double x = PdfBuilder.MARGIN, w = p.usable();
        p.paragraph(MANAGEMENT_LABEL, x, w, 8, false);
        p.advance(8);
        p.text("Income statement", x, w, 11, true, Align.LEFT).advance(15);
        List<List<String>> rows = new ArrayList<>();
        for (var r : is.rows()) rows.add(List.of(r.label() == null ? "" : r.label(), r.amount() == null ? "" : money(r.amount(), dec)));
        p.table(List.of(new Col("", 385, Align.LEFT), new Col("Amount", 130, Align.RIGHT)), rows, 8.5);
        p.ensure(60).advance(12).text("Balance sheet as at " + to, x, w, 11, true, Align.LEFT).advance(15);
        List<List<String>> b = new ArrayList<>();
        for (var blocks : List.of(bs.assets(), bs.equityLiab())) {
            for (var blk : blocks) {
                b.add(List.of(blk.title(), ""));
                for (var l : blk.lines()) b.add(List.of("   " + l.label(), money(l.amount(), dec)));
                b.add(List.of("   Total " + blk.title(), money(blk.total(), dec)));
            }
            b.add(List.of(blocks == bs.assets() ? "TOTAL ASSETS" : "TOTAL EQUITY AND LIABILITIES", money(blocks == bs.assets() ? bs.totalAssets() : bs.totalEquityLiab(), dec)));
        }
        p.table(List.of(new Col("", 385, Align.LEFT), new Col("Amount", 130, Align.RIGHT)), b, 8.5);
        return p.build();
    }

    /** E-mail a PDF through the mail channel; a person presses send. Returns the channel's result (anything but transmitted() is "not sent"). */
    public MailResult email(String company, List<String> to, String subject, String body, String relatedKind, String relatedNumber, String fileName, byte[] pdf, boolean resend, Principal by) {
        require(company);
        if (to == null || to.isEmpty() || to.stream().anyMatch(a -> a == null || !a.contains("@"))) throw new PlatformException.Invalid("Give at least one recipient e-mail address.");
        return mail.send(new DocumentMailChannel.DocumentMail("FI_OUTPUT", to, subject, body, relatedKind, relatedNumber, fileName, "application/pdf", pdf, resend), by);
    }
}
