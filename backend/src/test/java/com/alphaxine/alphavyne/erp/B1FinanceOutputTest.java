package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.CustomerStatementService;
import com.alphaxine.alphavyne.fi.internal.service.FiOutputService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B1 Finance PDF output and e-mail (FI-083, FI-084, FI-151, FI-152): the PDF carries the numbers of the report it prints; refused while off. */
class B1FinanceOutputTest {
    @Test void statementVoucherAndFinancialStatementsPrintFromTheLedgerAndEmailGoesThroughTheChannel() {
        B1Env e = B1Env.inMemory();
        String c = e.fiEnv.partner("CUSTOMER");
        e.fiEnv.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-09-01"), "INR", "sd", "SD_BILLING", "B-1", c, null, null, Map.of(),
                List.of(new PostingRequest.Item("GROSS", 123_456_00L), new PostingRequest.Item("NET", 123_456_00L)), List.of(), "sd"));
        List<DocumentMailChannel.DocumentMail> sent = new ArrayList<>();
        DocumentMailChannel channel = (m, by) -> { sent.add(m); return new MailResult(1, MailResult.SENT, "id", "", false); };
        var statements = new CustomerStatementService(e.fiEnv.subledger, e.cash, e.p.config(), e.p.org());
        FiOutputService out = new FiOutputService(statements, e.cash, e.fiEnv.reports, e.fiEnv.store, null, e.p.config(), channel, e.entryChange);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> out.voucherPdf("1000", "JV/x")).getMessage().contains("switched off"));
        e.p.config().values.put(FiB1.CFG_OUTPUT, true);
        e.p.config().values.put(FiB1.CFG_OUTPUT_NAME, "Alphaxine Test Co");
        String entry = e.fiEnv.store.entries("1000").get(0).number();
        String v = PdfBuilder.textOf(out.voucherPdf("1000", entry));
        assertTrue(v.contains("Journal voucher") && v.contains(entry) && v.contains("Alphaxine Test Co") && v.contains("1,23,456.00"), v);
        String st = PdfBuilder.textOf(out.statementPdf("1000", c, null, LocalDate.parse("2026-11-19")));
        assertTrue(st.contains("Statement of account") && st.contains("1,23,456.00") && st.contains("Open items"), st);
        String fs = PdfBuilder.textOf(out.financialStatementsPdf("1000", Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2026-11-19")));
        assertTrue(fs.contains("Income statement") && fs.contains("Balance sheet") && fs.contains("not a statutory statement"), fs);
        assertEquals(1, sent.size() + 1, "nothing sent yet");
        MailResult r = out.email("1000", List.of("ar@customer.example"), "Voucher", "see attached", "FI_DOC", entry, "v.pdf", out.voucherPdf("1000", entry), false, null);
        assertTrue(r.transmitted());
        assertEquals("application/pdf", sent.get(0).contentType());
        assertThrows(PlatformException.Invalid.class, () -> out.email("1000", List.of("nobody"), "x", "x", "k", "n", "f", new byte[0], false, null));
    }
}
