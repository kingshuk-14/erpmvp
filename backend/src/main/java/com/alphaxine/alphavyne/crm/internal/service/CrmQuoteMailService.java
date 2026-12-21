package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel;
import com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel.DocumentMail;
import com.alphaxine.alphavyne.platform.mail.api.MailDocTypes;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * E-mail of the quote PDF to the customer (CRM-020). A person presses send: the PDF is made by {@link CrmQuotePdfService} (so the same switch and layout apply), mailed through the document mail channel (sender identity of the kind
 * SALES_DOCUMENT; no sender means refused) and the dispatch is kept on the quote with who, when and to which address. A draft quote is not mailed.
 */
@Service
public class CrmQuoteMailService {
    private final CrmQuotePdfService pdf;
    private final DocumentMailChannel mail;
    private final Supplier<DocEngine> engines;
    private final RecordStores stores;
    private final MasterDataDirectory md;
    private final AuditLog audit;
    private final ConfigApi config;
    private final Clock clock;

    @Autowired
    public CrmQuoteMailService(CrmQuotePdfService pdf, DocumentMailChannel mail, @org.springframework.context.annotation.Lazy DocEngine engine, RecordStores stores, MasterDataDirectory md, AuditLog audit, ConfigApi config, Clock clock) {
        this(pdf, mail, () -> engine, stores, md, audit, config, clock);
    }

    public CrmQuoteMailService(CrmQuotePdfService pdf, DocumentMailChannel mail, Supplier<DocEngine> engines, RecordStores stores, MasterDataDirectory md, AuditLog audit, ConfigApi config, Clock clock) {
        this.pdf = pdf; this.mail = mail; this.engines = engines; this.stores = stores; this.md = md; this.audit = audit; this.config = config; this.clock = clock;
    }

    public record SendResult(boolean sent, String detail, String to) {}

    @Transactional
    public SendResult send(String quote, String company, String toAddress, Principal by) {
        Doc q = engines.get().get("crm", CrmA1Types.QUOTE, quote, by);
        if ("DRAFT".equals(q.status()) || "SUPERSEDED".equals(q.status())) throw new PlatformException.Invalid("Quote " + quote + " is " + q.status() + "; send or accept it before mailing the PDF.");
        String to = toAddress != null && !toAddress.isBlank() ? toAddress.trim() : q.partnerId() == null || md == null ? null : md.partnerCard(q.partnerId()).map(MasterDataDirectory.PartnerCard::email).orElse(null);
        if (to == null || to.isBlank()) throw new PlatformException.Invalid("The customer " + q.partnerId() + " has no e-mail address; add it in Master data or give an address.");
        byte[] bytes = pdf.pdf(quote, company, by);
        String name = config.string(com.alphaxine.alphavyne.crm.api.CrmB1.CFG_QUOTE_NAME, company);
        MailResult r = mail.send(new DocumentMail(MailDocTypes.SALES_DOCUMENT, List.of(to), "Quotation " + quote + (name == null || name.isBlank() ? "" : " from " + name), "Please find quotation " + quote + " attached.", "CRM_QUOTE", quote, "quote-" + quote + ".pdf", "application/pdf", bytes, false), by);
        if (r.transmitted()) {
            var s = stores.of("crm");
            Doc cur = s.findForUpdate(q.kind(), q.number()).orElse(null);
            if (cur != null) {
                List<Object> h = cur.data().get("outputs") instanceof List<?> l ? new ArrayList<>(l) : new ArrayList<>();
                h.add(Data.mapOf("medium", "EMAIL", "by", by.username(), "at", Instant.now(clock).truncatedTo(ChronoUnit.SECONDS).toString(), "to", to, "ref", r.providerMessageId()));
                s.update(cur.put("outputs", h));
            }
            audit.record(AuditEvent.of(by.username(), "crm", "QUOTE_EMAIL", "CRM_QUOTE", quote).withDetail("sent to " + to));
        }
        return new SendResult(r.transmitted(), r.detail() == null || r.detail().isBlank() ? r.status() : r.detail(), to);
    }
}
