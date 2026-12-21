package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.PoTransmission;
import com.alphaxine.alphavyne.mm.internal.config.MmPoPdfConfigKeys;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The purchase order PDF (WP-09, A-410): letterhead from configuration, vendor, line table with HSN/SAC and the tax AS ENTERED (nothing is calculated, the tax engine is off), total in words
 * (lakh/crore), standard terms from configuration, a signature block with the releasing approver and the release time (recorded when the order was released), an optional
 * "NOT A TAX INVOICE" watermark. The same order always gives the same bytes. Sending goes through {@link PoTransmission}; with no mail channel installed nothing is sent.
 */
@Component
public class PoPdfService {
    static final Set<String> PRINTABLE = Set.of("RELEASED", "PARTIALLY_RECEIVED", "RECEIVED", "CLOSED");

    private final RecordStores stores;
    private final MasterDataDirectory md;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;
    private final List<PoTransmission> channels;

    @Autowired
    public PoPdfService(RecordStores stores, MasterDataDirectory md, ConfigApi config, AuditLog audit, Clock clock, List<PoTransmission> channels) {
        this.stores = stores;
        this.md = md;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
        this.channels = channels;
    }

    public boolean enabled(String company) { return config.bool(MmPoPdfConfigKeys.ENABLED, company); }

    /** The first channel that really sends, else the placeholder. */
    PoTransmission channel() { return channels.stream().filter(PoTransmission::available).findFirst().orElseGet(() -> channels.isEmpty() ? new NoopPoTransmission() : channels.get(0)); }

    public Map<String, Object> status(Doc po) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled(po.companyCode()));
        m.put("printable", PRINTABLE.contains(po.status()));
        m.put("channelAvailable", channel().available());
        m.put("transmittedAt", Data.str(po.data(), "transmittedAt"));
        m.put("transmittedTo", Data.str(po.data(), "transmittedTo"));
        return m;
    }

    /** MM-034: with {@code mm.output.rules_required} on, an output rule must allow the medium for this vendor and value. */
    void ruleCheck(String kind, Doc d, String medium) {
        if (!config.bool(com.alphaxine.alphavyne.mm.internal.config.MmA1Config.OUTPUT_RULES, d.companyCode())) return;
        var rules = com.alphaxine.alphavyne.platform.common.output.OutputRules.of(stores.of("mm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + com.alphaxine.alphavyne.mm.api.MmA1Types.OUTPUT_RULE).status("ACTIVE").limit(500)), kind, "vendor");
        if (com.alphaxine.alphavyne.platform.common.output.OutputRules.pick(rules, medium, d.partnerId(), d.amount()).isEmpty())
            throw new PlatformException.Invalid(List.of("No output rule allows " + medium + " for " + kind + " " + d.number() + " and vendor " + d.partnerId() + "; add one under Admin Console, Module configuration, Output rules for purchasing."));
    }

    private void check(Doc po) {
        if (!enabled(po.companyCode())) throw new PlatformException.Invalid(List.of("The purchase order PDF is switched off for company code " + po.companyCode() + " (setting " + MmPoPdfConfigKeys.ENABLED + ")."));
        if (!PRINTABLE.contains(po.status())) throw new PlatformException.Invalid(List.of("Purchase order " + po.number() + " is " + po.status() + "; only a released order can be printed or sent."));
    }

    public byte[] render(Doc po) {
        check(po);
        ruleCheck("PO", po, "PRINT");
        String co = po.companyCode(), cur = po.currency() == null ? "" : po.currency();
        int dec = md.currencyMinorUnits(cur).orElse(2);
        PdfBuilder p = new PdfBuilder(config.string(MmPoPdfConfigKeys.FOOTER, co));
        if (config.bool(MmPoPdfConfigKeys.WATERMARK, co)) p.watermark("NOT A TAX INVOICE");
        double x = PdfBuilder.MARGIN, w = p.usable();

        p.text(config.string(MmPoPdfConfigKeys.NAME, co), x, w, 15, true, Align.LEFT).advance(21);
        p.paragraph(config.string(MmPoPdfConfigKeys.ADDRESS, co), x, w, 9, false);
        String gstin = config.string(MmPoPdfConfigKeys.GSTIN, co);
        if (!gstin.isBlank()) p.paragraph("GSTIN: " + gstin, x, w, 9, false);
        p.advance(6).rule().advance(8);
        String title = config.string(MmPoPdfConfigKeys.TITLE, co);
        p.text(title.isBlank() ? "Purchase Order" : title, x, w, 13, true, Align.CENTER).advance(22);

        MasterDataDirectory.PartnerCard v = md.partnerCard(po.partnerId()).orElse(null);
        StringBuilder to = new StringBuilder("Vendor\n");
        if (v != null) {
            to.append(v.name());
            if (v.address() != null) to.append('\n').append(v.address());
            if (v.city() != null) to.append('\n').append(v.city());
            if (v.country() != null) to.append(' ').append(v.country());
            if (v.taxId() != null) to.append("\nGSTIN/PAN: ").append(v.taxId());
        } else to.append(po.partnerId() == null ? "" : po.partnerId());
        StringBuilder meta = new StringBuilder("Order no: ").append(po.number()).append("\nOrder date: ").append(po.docDate());
        if (Data.str(po.data(), "plant") != null) meta.append("\nPlant: ").append(Data.str(po.data(), "plant"));
        if (Data.str(po.data(), "requisition") != null) meta.append("\nRequisition: ").append(Data.str(po.data(), "requisition"));
        if (Data.str(po.data(), "paymentTerms") != null) meta.append("\nPayment terms: ").append(Data.str(po.data(), "paymentTerms"));
        meta.append("\nCurrency: ").append(cur);
        boolean texts = config.bool(com.alphaxine.alphavyne.mm.api.MmW1.CFG_PDF_TEXTS, co);   // A-1520
        if (texts) {
            if (Data.str(po.data(), "incoterm") != null) meta.append("\nIncoterm: ").append(Data.str(po.data(), "incoterm")).append(Data.str(po.data(), "incotermPlace") == null ? "" : " " + Data.str(po.data(), "incotermPlace"));
            if (Data.str(po.data(), "vendorContact") != null) meta.append("\nVendor contact: ").append(Data.str(po.data(), "vendorContact"));
            if (Data.str(po.data(), "validTo") != null) meta.append("\nValid ").append(Data.str(po.data(), "validFrom") == null ? "" : Data.str(po.data(), "validFrom") + " ").append("to ").append(Data.str(po.data(), "validTo"));
        }
        double hl = p.block(to.toString(), x, w / 2 - 10, 9, false), hr = p.block(meta.toString(), x + w / 2, w / 2, 9, false);
        p.advance(Math.max(hl, hr) + 10);
        if (texts && Data.str(po.data(), "shipTo") != null) { p.paragraph("Deliver to: " + Data.str(po.data(), "shipTo"), x, w, 9, false); p.advance(4); }
        if (texts && Data.str(po.data(), "headerText") != null) { p.paragraph(Data.str(po.data(), "headerText"), x, w, 9, false); p.advance(6); }

        List<Col> cols = List.of(new Col("#", 22, Align.LEFT), new Col("Description", 150, Align.LEFT), new Col("HSN/SAC", 52, Align.LEFT), new Col("Qty", 50, Align.RIGHT),
                new Col("Delivery", 52, Align.LEFT), new Col("Unit price", 62, Align.RIGHT), new Col("Net value", 66, Align.RIGHT), new Col("Tax", 61, Align.RIGHT));
        List<List<String>> rows = new ArrayList<>();
        long net = 0, tax = 0;
        int i = 0;
        for (Map<String, Object> l : Data.lines(po.data())) {
            i++;
            long v1 = Data.lng(l, "netAmount"), t = l.get("taxAmount") == null ? 0 : Data.lng(l, "taxAmount");
            net += v1; tax += t;
            String mat = Data.str(l, "material");
            String desc = mat == null ? (Data.str(l, "serviceType") == null ? "" : Data.str(l, "serviceType")) : md.materialDescription(mat).map(d -> mat + " " + d).orElse(mat);
            if (texts && Data.str(l, "lineText") != null) desc = desc + " - " + Data.str(l, "lineText");
            rows.add(List.of(String.valueOf(i), desc, Data.str(l, "hsnSac") == null ? "" : Data.str(l, "hsnSac"), Qty.text(Data.lng(l, "qtyMilli")) + " " + (Data.str(l, "uom") == null ? "" : Data.str(l, "uom")),
                    Data.str(l, "deliveryDate") == null ? "" : Data.str(l, "deliveryDate"), IndianMoney.group(Data.lng(l, "unitPrice"), dec), IndianMoney.group(v1, dec), IndianMoney.group(t, dec)));
        }
        p.table(cols, rows, 8.5);

        p.advance(8).ensure(90);
        double lx = x + w - 230;
        total(p, lx, "Net value", IndianMoney.group(net, dec), false);
        total(p, lx, "Tax (as entered)", IndianMoney.group(tax, dec), false);
        total(p, lx, "Order total (" + cur + ")", IndianMoney.group(net + tax, dec), true);
        p.advance(6);
        p.paragraph("Total in words: " + IndianMoney.inWords(net + tax, cur, dec), x, w, 9, true);
        if (Data.str(po.data(), "note") != null) { p.advance(4); p.paragraph("Note: " + Data.str(po.data(), "note"), x, w, 9, false); }
        String terms = config.string(MmPoPdfConfigKeys.TERMS, co);
        if (texts && Data.str(po.data(), "termsText") != null) terms = terms.isBlank() ? Data.str(po.data(), "termsText") : terms + "\n" + Data.str(po.data(), "termsText");
        if (!terms.isBlank()) { p.advance(8).ensure(40); p.paragraph("Terms and conditions", x, w, 9, true); p.paragraph(terms, x, w, 8.5, false); }

        p.advance(10).ensure(95);
        String by = Data.str(po.data(), "releasedBy"), at = Data.str(po.data(), "releasedAt");
        p.paragraph("Released by: " + (by == null ? "not recorded" : by), x + w - 250, 250, 9, false);
        p.paragraph("Released at: " + (at == null ? "not recorded" : at.replace('T', ' ').replace("Z", " UTC")), x + w - 250, 250, 9, false);
        p.advance(30);
        p.rule(x + w - 200, x + w, 0.5).advance(3);
        String sig = config.string(MmPoPdfConfigKeys.SIGNATORY, co);
        p.text(sig.isBlank() ? "Authorised signatory" : sig, x + w - 200, 200, 9, false, Align.RIGHT);
        return p.build();
    }

    private static void total(PdfBuilder p, double x, String label, String amount, boolean bold) {
        p.ensure(16);
        p.text(label, x, 230, 9.5, bold, Align.LEFT).text(amount, x, 230, 9.5, bold, Align.RIGHT).advance(15);
    }

    public record SendResult(boolean sent, String detail, String reference, String to) {}

    /**
     * Sends the PDF through the mail channel. With no channel installed (the placeholder) nothing happens and the order is NOT marked; when a channel accepts the message the order records
     * who it was sent to and when (transmittedAt, transmittedTo, transmittedRef) and an audit event is written; sending again is allowed and writes a PO_RESENT audit event (who, when, address, marked as a re-send). The vendor's e-mail address is the one on the business partner; a vendor without one is refused (the printed order goes instead), there is no override.
     */
    @Transactional
    public SendResult send(Doc po, String actor) {
        check(po);
        ruleCheck("PO", po, "EMAIL");
        MasterDataDirectory.PartnerCard v = md.partnerCard(po.partnerId()).orElse(null);
        String to = v == null ? null : v.email();
        PoTransmission ch = channel();
        if (!ch.available()) return new SendResult(false, ch.send(new PoTransmission.Message(po.number(), po.partnerId(), to, null, null, null, null)).detail(), null, to);
        if (to == null || to.isBlank()) throw new PlatformException.Invalid(List.of("Vendor " + po.partnerId() + " has no e-mail address; add it in Master data before sending."));
        byte[] pdf = render(po);
        String name = config.string(MmPoPdfConfigKeys.NAME, po.companyCode());
        PoTransmission.Outcome o = ch.send(new PoTransmission.Message(po.number(), po.partnerId(), to, "Purchase order " + po.number() + (name.isBlank() ? "" : " from " + name),
                "Please find purchase order " + po.number() + " attached.", "purchase-order-" + po.number() + ".pdf", pdf));
        if (!o.sent()) return new SendResult(false, o.detail(), o.reference(), to);
        Doc cur = stores.of("mm").findForUpdate(MmDocTypes.PO, po.number()).orElseThrow(() -> new PlatformException.NotFound("Purchase order " + po.number() + " not found."));
        Map<String, Object> m = new LinkedHashMap<>(cur.data());
        Instant at = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS);
        // A-789: a re-send is allowed and audited: who, when, to which address, and that it is a re-send (the first transmission stays on the order)
        String firstAt = Data.str(cur.data(), "transmittedAt"), firstTo = Data.str(cur.data(), "transmittedTo");
        boolean resend = firstAt != null;
        if (resend) {
            m.putIfAbsent("firstTransmittedAt", firstAt); m.putIfAbsent("firstTransmittedTo", firstTo);
            m.put("resendCount", (cur.data().get("resendCount") == null ? 0L : Data.lng(cur.data(), "resendCount")) + 1);
        }
        m.put("transmittedAt", at.toString()); m.put("transmittedTo", to);
        if (o.reference() != null) m.put("transmittedRef", o.reference());
        if (!stores.of("mm").update(new Doc(cur.id(), cur.kind(), cur.number(), cur.companyCode(), cur.status(), cur.partnerId(), cur.docDate(), cur.currency(), cur.amount(), m, cur.createdBy(), cur.createdAt(), actor, at, cur.version())))
            throw new PlatformException.Conflict("Purchase order " + po.number() + " was changed concurrently; retry.");
        if (resend) audit.record(AuditEvent.of(actor, "mm", "PO_RESENT", "MM_PO", po.number()).withDetail("RE-SEND by " + actor + " at " + at + " to " + to + " (previously sent " + firstAt + " to " + firstTo + ")")
                .withAfter(Map.of("resend", true, "to", to, "at", at.toString(), "by", actor)));
        else audit.record(AuditEvent.of(actor, "mm", "PO_TRANSMITTED", "MM_PO", po.number()).withDetail("to " + to));
        return new SendResult(true, o.detail(), o.reference(), to);
    }

    /** A change notice for an applied PO change document: the order, the version, the reason and each changed line (old and new value). Needs the same switches as the order PDF. */
    public byte[] changeNotice(Doc change, Doc po) {
        if (!"APPLIED".equals(change.status())) throw new PlatformException.Invalid(List.of("Change " + change.number() + " is " + change.status() + "; a notice is made for an applied change."));
        if (!enabled(po.companyCode())) throw new PlatformException.Invalid(List.of("The purchase order PDF is switched off for company code " + po.companyCode() + " (setting " + MmPoPdfConfigKeys.ENABLED + ")."));
        ruleCheck("POCHANGE", change, "PRINT");
        String co = po.companyCode(), cur = po.currency() == null ? "" : po.currency();
        int dec = md.currencyMinorUnits(cur).orElse(2);
        PdfBuilder p = new PdfBuilder(config.string(MmPoPdfConfigKeys.FOOTER, co));
        double x = PdfBuilder.MARGIN, w = p.usable();
        p.text(config.string(MmPoPdfConfigKeys.NAME, co), x, w, 15, true, Align.LEFT).advance(21);
        p.paragraph(config.string(MmPoPdfConfigKeys.ADDRESS, co), x, w, 9, false);
        p.advance(6).rule().advance(8);
        p.text("Purchase order change notice", x, w, 13, true, Align.CENTER).advance(22);
        MasterDataDirectory.PartnerCard v = md.partnerCard(po.partnerId()).orElse(null);
        p.paragraph("Vendor: " + (v == null ? po.partnerId() : v.name()), x, w, 9, false);
        p.paragraph("Order " + po.number() + ", now version " + Data.lng(change.data(), "appliedVersion") + "; change " + change.number() + ".", x, w, 9, false);
        p.paragraph("Reason: " + Data.str(change.data(), "reason"), x, w, 9, false);
        p.paragraph("Order value " + IndianMoney.group(Data.lng(change.data(), "oldTotal"), dec) + " before, " + IndianMoney.group(Data.lng(change.data(), "newTotal"), dec) + " " + cur + " after.", x, w, 9, true);
        p.advance(8);
        List<Col> cols = List.of(new Col("Line", 40, Align.LEFT), new Col("Changed", 150, Align.LEFT), new Col("Before", 160, Align.RIGHT), new Col("After", 165, Align.RIGHT));
        List<List<String>> rows = new ArrayList<>();
        List<?> log = po.data().get("changeLog") instanceof List<?> l ? l : List.of();
        for (Object e : log) if (e instanceof Map<?, ?> m && change.number().equals(m.get("change")) && m.get("changes") instanceof List<?> cs)
            for (Object c : cs) { @SuppressWarnings("unchecked") Map<String, Object> cm = (Map<String, Object>) c; String f = String.valueOf(cm.get("field"));
                boolean money = f.equals("unitPrice"), qty = f.equals("qty") || f.equals("rejected");
                rows.add(List.of(String.valueOf(cm.get("lineNo")), f, fmt(cm.get("from"), money, qty, dec), fmt(cm.get("to"), money, qty, dec))); }
        p.table(cols, rows, 8.5);
        if (Data.str(change.data(), "vendorNote") != null) { p.advance(8); p.paragraph("Note: " + Data.str(change.data(), "vendorNote"), x, w, 9, false); }
        return p.build();
    }

    private static String fmt(Object v, boolean money, boolean qty, int dec) {
        if (v == null) return "";
        if (money) return IndianMoney.group(Long.parseLong(v.toString()), dec);
        if (qty) return Qty.text(Long.parseLong(v.toString()));
        return v.toString();
    }
}
