package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW4;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W4 CRM: the satisfaction survey is sent by a person, once per ticket, only after resolution. */
class CrmW4Test {
    private static final class Fix {
        final CommercialW4Env e = CommercialW4Env.inMemory();
        final String cust = e.partner("CUSTOMER");

        Doc ticket(boolean resolved) {
            Doc t = e.create("crm", CrmDocTypes.TICKET, m("subject", "SAP login fails", "priority", "HIGH", "customer", cust), null);
            return resolved ? e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "resolve", m("resolution", "done"), e.power) : t;
        }
    }

    @Test void sendingNeedsTheSwitchAResolvedTicketAndAnAddress() {
        Fix f = new Fix();
        Doc open = f.ticket(false), done = f.ticket(true);
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW4.send(done.number(), "a@b.example", f.e.user), "off");
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW4.pending());
        f.e.p.config().values.put(CrmW4.CFG_SURVEY_SEND, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW4.send(open.number(), "a@b.example", f.e.user), "not resolved");
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW4.send(done.number(), "not-an-address", f.e.user));
        assertEquals(0, f.e.sentMail.size());
    }

    @Test void oneSurveyPerTicketAndTheSendIsRecorded() {
        Fix f = new Fix();
        Doc done = f.ticket(true);
        f.e.p.config().values.put(CrmW4.CFG_SURVEY_SEND, true);
        assertEquals(1, f.e.crmW4.pending().size());
        Map<String, Object> r = f.e.crmW4.send(done.number(), "Client@Example.com", f.e.user);
        assertEquals(true, r.get("sent"));
        assertEquals(1, f.e.sentMail.size());
        assertEquals("client@example.com", f.e.sentMail.get(0).to().get(0));
        assertTrue(f.e.sentMail.get(0).subject().contains(done.number()));
        Doc t = f.e.p.records().of("crm").find(CrmDocTypes.TICKET, done.number()).orElseThrow();
        assertNotNull(Data.str(t.data(), "surveySentAt"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW4.send(done.number(), "client@example.com", f.e.user), "once");
        assertEquals(0, f.e.crmW4.pending().size());
    }

    @Test void aFailedSendIsNotRecordedAndAnAnsweredTicketIsNotSent() {
        Fix f = new Fix();
        Doc done = f.ticket(true), answered = f.ticket(true);
        f.e.p.config().values.put(CrmW4.CFG_SURVEY_SEND, true);
        f.e.mailFails = true;
        assertEquals(false, f.e.crmW4.send(done.number(), "c@example.com", f.e.user).get("sent"));
        assertFalse(Data.str(f.e.p.records().of("crm").find(CrmDocTypes.TICKET, done.number()).orElseThrow().data(), "surveySentAt") != null);
        f.e.mailFails = false;
        assertEquals(true, f.e.crmW4.send(done.number(), "c@example.com", f.e.user).get("sent"), "can be retried");
        f.e.p.config().values.put(CrmB2.CFG_CSAT, true);
        f.e.create("crm", CrmB2.CSAT, m("ticket", answered.number(), "customer", f.cust, "score", 5L), null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW4.send(answered.number(), "c@example.com", f.e.user));
        assertEquals(List.of(), f.e.crmW4.pending());
    }
}
