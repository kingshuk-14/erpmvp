package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.output.OutputRules;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel.DocumentMail;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Output of sales documents (SD-071): a rule (reference data) decides whether a quotation, order confirmation, delivery note, invoice or credit memo may be printed or e-mailed to a customer. The layout is one
 * plain document layout; the company name, address and footer are configuration and nothing statutory is built in (tax identifiers are printed from the business partner as typed). Closed (fail closed) until
 * {@code sd.output.enabled} is on and a rule allows the medium.
 */
@Service
public class SdOutputService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MasterDataDirectory md;
    private final AuditLog audit;
    private final Clock clock;
    private final DocEngine engine;
    private final DocumentMailChannel mail;

    public SdOutputService(RecordStores stores, ConfigApi config, MasterDataDirectory md, AuditLog audit, Clock clock, DocEngine engine, DocumentMailChannel mail) {
        this.stores = stores; this.config = config; this.md = md; this.audit = audit; this.clock = clock; this.engine = engine; this.mail = mail;
    }

    private static final Map<String, String> TITLES = Map.of("QUOTATION", "Quotation", "ORDER", "Order confirmation", "DELIVERY", "Delivery note", "BILLING", "Invoice", "CREDIT_MEMO", "Credit memo");

    private Doc load(String kind, String number, Principal by) {
        if (!TITLES.containsKey(kind)) throw new PlatformException.Invalid("Output is defined for " + TITLES.keySet() + ".");
        return engine.get("sd", kind, number, by);
    }

    private List<OutputRules.Rule> rules(String kind) {
        return OutputRules.of(stores.of("sd").list(RecordStore.Query.of("ref." + SdA1Types.OUTPUT_RULE).status("ACTIVE").limit(500)), kind, "customer");
    }

    /** What may be done with the document: per medium the rule that allows it, or the reason it is closed. */
    public Map<String, Object> status(String kind, String number, Principal by) {
        Doc d = load(kind, number, by);
        boolean on = config.bool(SdA1Config.OUTPUT_ENABLED, d.companyCode());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", on); out.put("status", d.status());
        for (String medium : SdA1Types.MEDIA) {
            var r = on ? OutputRules.pick(rules(kind), medium, d.partnerId(), d.amount()) : java.util.Optional.<OutputRules.Rule>empty();
            out.put(medium.toLowerCase(), Data.mapOf("allowed", r.isPresent(), "rule", r.map(OutputRules.Rule::code).orElse(null)));
        }
        out.put("history", d.data().get("outputs") == null ? List.of() : d.data().get("outputs"));
        return out;
    }

    private OutputRules.Rule allow(Doc d, String kind, String medium) {
        if (!config.bool(SdA1Config.OUTPUT_ENABLED, d.companyCode())) throw new PlatformException.Invalid("Output of sales documents is switched off for company code " + d.companyCode() + " (setting " + SdA1Config.OUTPUT_ENABLED + ").");
        if ("DRAFT".equals(d.status()) || "CANCELLED".equals(d.status())) throw new PlatformException.Invalid(TITLES.get(kind) + " " + d.number() + " is " + d.status() + "; only a document that is in force can be printed or sent.");
        return OutputRules.pick(rules(kind), medium, d.partnerId(), d.amount()).orElseThrow(() -> new PlatformException.Invalid("No output rule allows " + medium + " for " + TITLES.get(kind) + " " + d.number() + "; add one under Admin Console, Module configuration, Output rules."));
    }

    @Transactional
    public byte[] render(String kind, String number, Principal by) {
        Doc d = load(kind, number, by);
        OutputRules.Rule rule = allow(d, kind, "PRINT");
        byte[] pdf = layout(d, kind, rule);
        history(d, "PRINT", by.username(), null, null);
        return pdf;
    }

    byte[] layout(Doc d, String kind, OutputRules.Rule rule) {
        String co = d.companyCode(), cur = d.currency() == null ? "" : d.currency();
        int dec = md.currencyMinorUnits(cur).orElse(2);
        PdfBuilder p = new PdfBuilder(config.string(SdA1Config.OUTPUT_FOOTER, co));
        double x = PdfBuilder.MARGIN, w = p.usable();
        String name = config.string(SdA1Config.OUTPUT_NAME, co);
        if (!name.isBlank()) p.text(name, x, w, 15, true, Align.LEFT).advance(21);
        String addr = config.string(SdA1Config.OUTPUT_ADDRESS, co);
        if (!addr.isBlank()) p.paragraph(addr, x, w, 9, false);
        p.advance(6).rule().advance(8);
        String title = rule.title() == null ? TITLES.get(kind) : rule.title();
        p.text(title, x, w, 13, true, Align.CENTER).advance(22);
        Doc order = null;
        MasterDataDirectory.PartnerCard c = md.partnerCard(Data.str(d.data(), "billTo") != null ? Data.str(d.data(), "billTo") : d.partnerId()).orElse(null);
        StringBuilder to = new StringBuilder("To\n");
        if (c != null) {
            to.append(c.name());
            if (c.address() != null) to.append('\n').append(c.address());
            if (c.city() != null) to.append('\n').append(c.city());
            if (c.country() != null) to.append(' ').append(c.country());
            if (c.taxId() != null) to.append("\nTax ID: ").append(c.taxId());
        } else to.append(d.partnerId() == null ? "" : d.partnerId());
        StringBuilder meta = new StringBuilder("No: ").append(d.number()).append("\nDate: ").append(d.docDate() == null ? "" : d.docDate()).append("\nCurrency: ").append(cur);
        for (String[] k : new String[][] {{"validUntil", "Valid until"}, {"customerPO", "Your order"}, {"paymentTerms", "Payment terms"}, {"salesOrder", "Sales order"}, {"salesEmployee", "Contact"}})
            if (Data.str(d.data(), k[0]) != null) meta.append('\n').append(k[1]).append(": ").append(Data.str(d.data(), k[0]));
        double hl = p.block(to.toString(), x, w / 2 - 10, 9, false), hr = p.block(meta.toString(), x + w / 2, w / 2, 9, false);
        p.advance(Math.max(hl, hr) + 10);
        if (Data.str(d.data(), "headerText") != null) { p.paragraph(Data.str(d.data(), "headerText"), x, w, 9, false); p.advance(6); }   // SD-021
        boolean priced = !"DELIVERY".equals(kind);
        List<Col> cols = priced ? List.of(new Col("#", 24, Align.LEFT), new Col("Description", 215, Align.LEFT), new Col("Qty", 70, Align.RIGHT), new Col("Unit price", 100, Align.RIGHT), new Col("Net value", 106, Align.RIGHT))
                : List.of(new Col("#", 24, Align.LEFT), new Col("Description", 385, Align.LEFT), new Col("Qty", 106, Align.RIGHT));
        List<List<String>> rows = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String mat = Data.str(l, "material");
            String desc = mat == null ? (Data.str(l, "description") == null ? "" : Data.str(l, "description")) : md.materialDescription(mat).map(x1 -> mat + " " + x1).orElse(mat);
            if (Data.str(l, "text") != null) desc = desc + " - " + Data.str(l, "text");
            if (Data.str(l, "customerMaterial") != null) desc = desc + " (your ref. " + Data.str(l, "customerMaterial") + ")";
            long q = l.get("qtyMilli") != null ? Data.lng(l, "qtyMilli") : Qty.milli(l.get("qty"));
            String qty = Qty.text(q) + (Data.str(l, "uom") == null ? "" : " " + Data.str(l, "uom"));
            rows.add(priced ? List.of(String.valueOf(i), desc, qty, IndianMoney.group(Data.lng(l, "unitPrice"), dec), IndianMoney.group(l.get("netAmount") != null ? Data.lng(l, "netAmount") : Qty.value(q, Data.lng(l, "unitPrice")), dec)) : List.of(String.valueOf(i), desc, qty));
        }
        p.table(cols, rows, 8.5);
        if (priced) {
            p.advance(8).ensure(60);
            double lx = x + w - 230;
            p.text("Total (" + cur + ")", lx, 230, 10, true, Align.LEFT).text(IndianMoney.group(d.amount(), dec), lx, 230, 10, true, Align.RIGHT).advance(16);
            p.paragraph("In words: " + IndianMoney.inWords(d.amount(), cur, dec), x, w, 9, true);
        }
        if (Data.str(d.data(), "note") != null) { p.advance(4); p.paragraph("Note: " + Data.str(d.data(), "note"), x, w, 9, false); }
        if (Data.str(d.data(), "incoterm") != null) { p.advance(4); p.paragraph("Delivery terms: " + Data.str(d.data(), "incoterm"), x, w, 9, false); }
        if (Data.str(d.data(), "termsText") != null) { p.advance(4); p.paragraph("Terms: " + Data.str(d.data(), "termsText"), x, w, 8.5, false); }
        return p.build();
    }

    public record SendResult(boolean sent, String detail, String to) {}

    @Transactional
    public SendResult send(String kind, String number, String toAddress, Principal by) {
        Doc d = load(kind, number, by);
        OutputRules.Rule rule = allow(d, kind, "EMAIL");
        String to = toAddress != null && !toAddress.isBlank() ? toAddress.trim() : md.partnerCard(d.partnerId()).map(MasterDataDirectory.PartnerCard::email).orElse(null);
        if (to == null || to.isBlank()) throw new PlatformException.Invalid("The customer " + d.partnerId() + " has no e-mail address; add it in Master data or give an address.");
        byte[] pdf = layout(d, kind, rule);
        String name = config.string(SdA1Config.OUTPUT_NAME, d.companyCode());
        MailResult r = mail.send(new DocumentMail(MailDocTypes.SALES_DOCUMENT, List.of(to), TITLES.get(kind) + " " + d.number() + (name.isBlank() ? "" : " from " + name), "Please find " + TITLES.get(kind).toLowerCase() + " " + d.number() + " attached.", "SD_" + kind, d.number(),
                kind.toLowerCase().replace('_', '-') + "-" + d.number() + ".pdf", "application/pdf", pdf, false), by);
        if (r.transmitted()) history(d, "EMAIL", by.username(), to, r.providerMessageId());
        return new SendResult(r.transmitted(), r.detail() == null || r.detail().isBlank() ? r.status() : r.detail(), to);
    }

    private void history(Doc d, String medium, String actor, String to, String ref) {
        RecordStore s = stores.of("sd");
        Doc cur = s.findForUpdate(d.kind(), d.number()).orElse(null);
        if (cur == null) return;
        List<Object> h = cur.data().get("outputs") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
        h.add(Data.mapOf("medium", medium, "by", actor, "at", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString(), "to", to, "ref", ref));
        s.update(cur.put("outputs", h));
        audit.record(AuditEvent.of(actor, "sd", "OUTPUT_" + medium, "SD_" + d.kind(), d.number()).withDetail(to == null ? "printed" : "sent to " + to));
    }
}
