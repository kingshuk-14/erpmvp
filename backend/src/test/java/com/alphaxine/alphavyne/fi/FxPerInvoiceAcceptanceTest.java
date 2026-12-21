package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A-782 acceptance (CA, 2026-12-08): on one fixture, the sum of the per-invoice realised differences (sd.fx.enabled on) equals the previously netted figure (off) to the paisa, gains and losses on
 * separate lines, key names FX_REALISED_GAIN / FX_REALISED_LOSS unchanged. The same fixture runs on a real PostgreSQL in PostgresWave9FinanceTest.
 */
class FxPerInvoiceAcceptanceTest {
    static final String C = "1000", GAIN = "420500", LOSS = "550900", AR = "150100";

    /** Two USD invoices at different rates and one receipt covering both, with paise that do not divide evenly. */
    static long[] run(FiEnv env, boolean perInvoice) {
        String cust = env.partner("CUSTOMER");
        env.rate("USD", "INR", "2026-06-01", "84.1234").rate("USD", "INR", "2026-06-02", "87.6543").rate("USD", "INR", "2026-06-20", "85.4321");
        PostingResult b1 = bill(env, cust, "B1", "2026-06-01", 33_333), b2 = bill(env, cust, "B2", "2026-06-02", 66_667), r = receipt(env, cust, "R1", "2026-06-20", 100_000);
        List<OpenItem> items = env.subledger.openItems(C, "AR", cust, true);
        env.subledger.clear(C, List.of(id(items, b1), id(items, b2), id(items, r)), "A-782 acceptance", "fin", perInvoice);
        long gain = -bal(env, GAIN), loss = bal(env, LOSS);
        return new long[] {gain, loss, bal(env, AR)};
    }

    static PostingResult bill(FiEnv env, String cust, String id, String date, long usdMinor) {
        return env.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, C, LocalDate.parse(date), "USD", "sd", "SD_BILLING", id, cust, null, null, Map.of(),
                List.of(new PostingRequest.Item("GROSS", usdMinor), new PostingRequest.Item("NET", usdMinor)), List.of(), "sd"));
    }

    static PostingResult receipt(FiEnv env, String cust, String id, String date, long usdMinor) {
        return env.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, C, LocalDate.parse(date), "USD", "sd", "SD_RECEIPT", id, cust, null, null, Map.of(),
                List.of(new PostingRequest.Item("AMOUNT", usdMinor)), List.of(), "sd"));
    }

    static long id(List<OpenItem> items, PostingResult p) { return items.stream().filter(i -> i.entryNumber().equals(p.documentNumber())).findFirst().orElseThrow().id(); }

    static long bal(FiEnv env, String account) {
        return env.reports.trialBalance(C, Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(account)).mapToLong(r -> r.debit() - r.credit()).sum();
    }

    @Test void theSumOfThePerInvoiceDifferencesEqualsTheNettedFigureToThePaisa() {
        long[] netted = run(new FiEnv().company(C, "INR", null, 2026), false);      // sd.fx.enabled off: the old single netted line
        long[] split = run(new FiEnv().company(C, "INR", null, 2026), true);        // sd.fx.enabled on: per invoice
        assertEquals(0L, netted[2], "AR is cleared in both");
        assertEquals(0L, split[2]);
        assertTrue(netted[0] == 0 || netted[1] == 0, "the netted figure is one line: a gain or a loss, never both");
        assertTrue(split[0] > 0 && split[1] > 0, "per invoice there is a gain on one invoice and a loss on the other, on separate lines");
        assertEquals(netted[0] - netted[1], split[0] - split[1], "gains minus losses per invoice = the netted figure, to the paisa");
    }
}
