package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.config.FiConfigKeys;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.FiJournalHook;
import com.alphaxine.alphavyne.fi.internal.service.JournalRequestService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import java.util.List;
import org.junit.jupiter.api.Test;

/** FI-013: maker-checker on manual postings (parked journal), the not-configurable rule that the maker cannot post, approval chain, switch that closes the direct endpoints. */
class ParkedJournalTest {
    private final FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
    private final ErpEnv.Parts parts = ErpEnv.inMemoryParts(fi);
    private final JournalRequestService journals = new JournalRequestService(fi.ledger, parts.config(), fi.org);
    private final ErpEnv e = new ErpEnv(parts) {
        @Override protected void extendHooks(List<DocHook> hooks) { hooks.add(new FiJournalHook(journals)); }
    };

    private Doc park(String lines) {
        return e.create("fi", FiDocTypes.PARKJV, ErpEnv.m("companyCode", "1000", "postingDate", "2026-06-10", "narration", "Accrual (test)", "linesText", lines), null);
    }

    private long balance(String account) {
        return fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(account)).mapToLong(r -> r.debit() - r.credit()).sum();
    }

    @Test void theMakerCannotPostTheirOwnJournalButASecondPersonCan() {
        Doc d = park("550100,5000,,Rent accrual\n240100,,5000,Rent accrual");
        assertEquals("DRAFT", d.status());
        assertEquals(5000, d.amount());
        assertEquals(0, balance("550100"), "parking posts nothing");
        PlatformException.Conflict c = assertThrows(PlatformException.Conflict.class, () -> e.act("fi", FiDocTypes.PARKJV, d.number(), "post", e.user));
        assertTrue(c.getMessage().contains("Segregation of duties"));
        assertEquals(0, balance("550100"));
        Doc posted = e.act("fi", FiDocTypes.PARKJV, d.number(), "post", e.approver);
        assertEquals("POSTED", posted.status());
        assertEquals(5000, balance("550100"));
        assertEquals(-5000, balance("240100"));
        assertEquals("approver", posted.data().get("postedBy"));
        assertEquals("sales.user", posted.data().get("preparedBy"));
    }

    @Test void anUnbalancedOrInvalidJournalCannotBeParked() {
        assertThrows(PlatformException.Invalid.class, () -> park("550100,5000,,x\n240100,,4000,x"));
        assertThrows(PlatformException.Invalid.class, () -> park("550100,abc,,x\n240100,,4000,x"));
        assertThrows(PlatformException.Invalid.class, () -> park("999999,5000,,x\n240100,,5000,x"));
    }

    @Test void withAnApprovalChainTheJournalWaitsAndTheApproverCannotBeTheMaker() {
        e.chain("fi.PARKJV", "workflow.approval.level1");
        Doc d = park("550100,7000,,x\n240100,,7000,x");
        Doc waiting = e.act("fi", FiDocTypes.PARKJV, d.number(), "post", e.user);
        assertEquals("IN_APPROVAL", waiting.status());
        assertEquals(0, balance("550100"));
        var req = e.workflow.latest("fi.PARKJV", d.number()).orElseThrow();
        assertThrows(PlatformException.Forbidden.class, () -> e.decisions.decide(req.id(), true, "own", e.user), "the maker cannot approve their own request");
        Doc after = e.approve("fi", FiDocTypes.PARKJV, d.number());
        assertEquals("POSTED", after.status());
        assertEquals(7000, balance("550100"));
    }

    @Test void aSwitchClosesTheDirectEndpointsAndAReversalGoesThroughAParkedJournalToo() {
        journals.assertDirectPostingAllowed("1000");   // off by default
        parts.config().values.put(FiConfigKeys.MAKER_CHECKER, true);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> journals.assertDirectPostingAllowed("1000")).getMessage().contains("park the journal"));
        Doc d = park("550100,3000,,x\n240100,,3000,x");
        String entry = (String) e.act("fi", FiDocTypes.PARKJV, d.number(), "post", e.approver).data().get("entryNumber");
        Doc rev = e.create("fi", FiDocTypes.PARKJV, ErpEnv.m("companyCode", "1000", "postingDate", "2026-06-11", "narration", "Wrong period", "reverseOf", entry), null);
        assertThrows(PlatformException.Conflict.class, () -> e.act("fi", FiDocTypes.PARKJV, rev.number(), "post", e.user));
        e.act("fi", FiDocTypes.PARKJV, rev.number(), "post", e.approver);
        assertEquals(0, balance("550100"));
    }
}
