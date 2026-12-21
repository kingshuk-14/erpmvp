package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmB1;
import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The PDF of a CRM quote (the A1 open item "no quote PDF"). Layout only: the lines, the discount on the whole quote and the net total are those of the quote document; the terms are the quote's own, or the
 * company's configured terms when the quote has none, and the validity is the quote's "valid until" date. Nothing is invented. A draft is printed with a DRAFT watermark. Refused while
 * {@code crm.quote.pdf_enabled} is off; the quote is read through the engine, so the caller's access rules apply.
 */
@Service
public class CrmQuotePdfService {
    private final Supplier<DocEngine> engines;
    private final ConfigApi config;
    private final MasterDataDirectory md;
    private final Clock clock;
    private final Supplier<com.alphaxine.alphavyne.platform.common.records.RecordStores> stores;

    @Autowired
    public CrmQuotePdfService(@org.springframework.context.annotation.Lazy DocEngine engine, ConfigApi config, MasterDataDirectory md, Clock clock, com.alphaxine.alphavyne.platform.common.records.RecordStores stores) { this(() -> engine, config, md, clock, stores); }

    public CrmQuotePdfService(Supplier<DocEngine> engines, ConfigApi config, MasterDataDirectory md, Clock clock) { this(engines, config, md, clock, (com.alphaxine.alphavyne.platform.common.records.RecordStores) null); }

    public CrmQuotePdfService(Supplier<DocEngine> engines, ConfigApi config, MasterDataDirectory md, Clock clock, com.alphaxine.alphavyne.platform.common.records.RecordStores stores) {
        this.engines = engines; this.config = config; this.md = md; this.clock = clock; this.stores = () -> stores;
    }

    private static String s(String v) { return v == null ? "" : v; }

    public byte[] pdf(String quote, String company, Principal by) {
        if (!config.bool(CrmB1.CFG_QUOTE_PDF, company)) throw new PlatformException.Invalid("The quote PDF is switched off (configuration " + CrmB1.CFG_QUOTE_PDF + ").");
        Doc q = engines.get().get("crm", CrmA1Types.QUOTE, quote, by);
        List<Map<String, Object>> lines = Data.lines(q.data());
        if (lines.isEmpty()) throw new PlatformException.Invalid("Quote " + quote + " has no lines.");
        String ccy = q.currency();
        int dec = md == null || ccy == null ? 2 : md.currencyMinorUnits(ccy).orElse(2);
        PdfBuilder p = new PdfBuilder(s(config.string(CrmB1.CFG_QUOTE_FOOTER, company)));
        if ("DRAFT".equals(q.status())) p.watermark("DRAFT");
        double x = PdfBuilder.MARGIN, w = p.usable();
        String name = config.string(CrmB1.CFG_QUOTE_NAME, company);
        p.text(name == null || name.isBlank() ? company : name, x, w, 15, true, Align.LEFT).advance(21);
        String addr = config.string(CrmB1.CFG_QUOTE_ADDRESS, company);
        if (addr != null && !addr.isBlank()) p.paragraph(addr, x, w, 9, false);
        p.advance(6).rule().advance(8);
        p.text("Quotation", x, w, 13, true, Align.CENTER).advance(18);
        String valid = Data.str(q.data(), "validUntil");
        p.text("Reference " + q.number() + " (version " + Data.lng(q.data(), "version") + ")  |  " + LocalDate.now(clock) + (valid == null ? "" : "  |  valid until " + valid) + "  |  amounts in " + ccy, x, w, 9, false, Align.CENTER).advance(16);
        String customer = Data.str(q.data(), "customer");
        if (customer != null) {
            MasterDataDirectory.PartnerCard c = md == null ? null : md.partnerCard(customer).orElse(null);
            StringBuilder b = new StringBuilder(c == null || c.name() == null ? customer : c.name());
            if (c != null && c.address() != null) b.append('\n').append(c.address());
            if (c != null && c.city() != null) b.append('\n').append(c.city());
            p.paragraph(b.toString(), x, w, 10, false);
            p.advance(4);
        }
        String attention = Data.str(q.data(), "attention");
        if (attention != null && !attention.isBlank()) p.text("Attention: " + attention, x, w, 9, false, Align.LEFT).advance(13);
        if (config.bool(CrmW1.CFG_QUOTE_PREPARED, company) && stores.get() != null) {
            String opp = Data.str(q.data(), "opportunity");
            String owner = opp == null ? null : stores.get().of("crm").find(CrmDocTypes.OPPORTUNITY, opp).map(o -> Data.str(o.data(), "owner")).orElse(null);
            if (owner != null) p.text("Prepared by: " + owner, x, w, 9, false, Align.LEFT).advance(13);
        }
        p.advance(6);
        List<List<String>> rows = new ArrayList<>();
        long gross = 0;
        for (Map<String, Object> l : lines) {
            long amount = Qty.value(Qty.milli(l.get("qty")), Data.lng(l, "unitPrice"));
            gross += amount;
            String desc = Data.str(l, "description") != null ? Data.str(l, "description") : s(Data.str(l, "material"));
            rows.add(List.of(String.valueOf(Data.lng(l, "lineNo")), desc, Qty.text(Qty.milli(l.get("qty"))) + " " + s(Data.str(l, "uom")), IndianMoney.group(Data.lng(l, "unitPrice"), dec), IndianMoney.group(amount, dec)));
        }
        p.table(List.of(new Col("#", 25, Align.LEFT), new Col("Description", 215, Align.LEFT), new Col("Quantity", 80, Align.RIGHT), new Col("Unit price", 95, Align.RIGHT), new Col("Amount", 100, Align.RIGHT)), rows, 8.5);
        p.advance(8);
        long bp = q.data().get("discountBp") == null ? 0 : Data.lng(q.data(), "discountBp");
        p.text("Lines: " + IndianMoney.group(gross, dec), x, w, 9, false, Align.RIGHT).advance(13);
        if (bp > 0) p.text("Discount " + (bp / 100.0) + " %", x, w, 9, false, Align.RIGHT).advance(13);
        p.text("Total: " + IndianMoney.group(q.amount(), dec), x, w, 10, true, Align.RIGHT).advance(16);
        String terms = Data.str(q.data(), "terms") != null ? Data.str(q.data(), "terms") : config.string(CrmB1.CFG_QUOTE_TERMS, company);
        String pay = Data.str(q.data(), "paymentTerms") != null ? Data.str(q.data(), "paymentTerms") : config.string(CrmW1.CFG_QUOTE_PAYMENT, company);
        if (pay != null && !pay.isBlank()) { p.ensure(30).text("Payment terms", x, w, 10, true, Align.LEFT).advance(14); p.paragraph(pay, x, w, 9, false); p.advance(6); }
        if (terms != null && !terms.isBlank()) { p.ensure(40).text("Terms", x, w, 10, true, Align.LEFT).advance(14); p.paragraph(terms, x, w, 9, false); }
        if (config.bool(CrmW1.CFG_QUOTE_ACCEPTANCE, company)) {
            p.advance(14).ensure(70).text("Acceptance", x, w, 10, true, Align.LEFT).advance(16);
            p.text("Accepted for the customer by (name): ______________________   Signature: ______________________   Date: ____________", x, w, 9, false, Align.LEFT).advance(16);
        }
        return p.build();
    }
}
