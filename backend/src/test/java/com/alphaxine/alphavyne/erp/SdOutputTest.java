package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.output.OutputRules;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import com.alphaxine.alphavyne.sd.internal.service.SdOutputService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-071 output determination, document PDF and e-mail over the real services (in-memory stores, a recording mail channel). */
class SdOutputTest {
    private final List<DocumentMailChannel.DocumentMail> sent = new ArrayList<>();

    private Doc confirmedOrder(SalesExtFixture f) {
        Doc o = f.order(f.customer, null, 2L, 10_000L);
        return f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
    }

    private SdOutputService service(SalesExtFixture f) {
        return new SdOutputService(f.e.p.records(), f.e.p.config(), f.e.p.md(), f.e.p.audit(), f.e.p.clock(), f.e.engine, (m, by) -> { sent.add(m); return new MailResult(1, MailResult.SENT, "msg-1", "sent", false); });
    }

    private static void rule(SalesExtFixture f, String code, Map<String, Object> data) { f.e.refs.create("sd", SdA1Types.OUTPUT_RULE, new ReferenceService.Change(code, true, data), f.e.user); }

    @Test
    void mostSpecificRuleWins() {
        var general = new OutputRules.Rule("G", "ORDER", "PRINT", null, 0, 5, null);
        var forCustomer = new OutputRules.Rule("C", "ORDER", "PRINT", "BP1", 0, 9, null);
        var big = new OutputRules.Rule("B", "ORDER", "PRINT", null, 1_000, 1, null);
        assertEquals("C", OutputRules.pick(List.of(general, forCustomer, big), "PRINT", "BP1", 5_000).orElseThrow().code());
        assertEquals("B", OutputRules.pick(List.of(general, forCustomer, big), "PRINT", "BP2", 5_000).orElseThrow().code());
        assertEquals("G", OutputRules.pick(List.of(general, forCustomer, big), "PRINT", "BP2", 500).orElseThrow().code());
        assertTrue(OutputRules.pick(List.of(general), "EMAIL", "BP2", 500).isEmpty());
    }

    @Test
    void outputIsClosedUntilSwitchedOnAndARuleAllowsTheMedium() {
        SalesExtFixture f = new SalesExtFixture();
        SdOutputService out = service(f);
        Doc o = confirmedOrder(f);
        assertThrows(PlatformException.Invalid.class, () -> out.render("ORDER", o.number(), f.e.user), "flag off");
        f.e.p.config().values.put(SdA1Config.OUTPUT_ENABLED, true);
        assertThrows(PlatformException.Invalid.class, () -> out.render("ORDER", o.number(), f.e.user), "no rule");
        rule(f, "ORD-PRINT", Map.of("docKind", "ORDER", "medium", "PRINT", "title", "Order confirmation (test)"));
        f.e.p.config().values.put(SdA1Config.OUTPUT_NAME, "Test Company");
        String text = PdfBuilder.textOf(out.render("ORDER", o.number(), f.e.user));
        assertTrue(text.contains(o.number()) && text.contains("Order confirmation (test)") && text.contains("Test Company") && text.contains("200.00"), text);
        assertTrue((Boolean) ((Map<?, ?>) out.status("ORDER", o.number(), f.e.user).get("print")).get("allowed"));
        assertFalse((Boolean) ((Map<?, ?>) out.status("ORDER", o.number(), f.e.user).get("email")).get("allowed"));
        assertThrows(PlatformException.Invalid.class, () -> out.send("ORDER", o.number(), "a@b.co", f.e.user), "print rule does not allow e-mail");
        Doc draft = f.order(f.customer, null, 1L, 10_000L);
        assertThrows(PlatformException.Invalid.class, () -> out.render("ORDER", draft.number(), f.e.user), "a draft is not printed");
    }

    @Test
    void emailGoesThroughTheChannelAndIsRecordedOnTheDocument() {
        SalesExtFixture f = new SalesExtFixture();
        SdOutputService out = service(f);
        f.e.p.config().values.put(SdA1Config.OUTPUT_ENABLED, true);
        rule(f, "ORD-MAIL", Map.of("docKind", "ORDER", "medium", "EMAIL"));
        Doc o = confirmedOrder(f);
        assertThrows(PlatformException.Invalid.class, () -> out.send("ORDER", o.number(), null, f.e.user), "the customer has no e-mail address and none was given");
        SdOutputService.SendResult r = out.send("ORDER", o.number(), "buyer@example.test", f.e.user);
        assertTrue(r.sent());
        assertEquals(1, sent.size());
        assertEquals("SALES_DOCUMENT", sent.get(0).docType());
        assertEquals("application/pdf", sent.get(0).contentType());
        assertEquals(1, ((List<?>) f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user).data().get("outputs")).size());
        assertEquals("buyer@example.test", Data.str((Map<String, Object>) ((List<?>) f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user).data().get("outputs")).get(0), "to"));
    }
}
