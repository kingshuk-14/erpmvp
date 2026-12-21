package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiW3Report;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.mail.api.MailApi;
import com.alphaxine.alphavyne.platform.mail.api.MailRequest;
import com.alphaxine.alphavyne.platform.mail.api.MailResult;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * E-mail of a Finance record from a configured template (FI-153). A person sends it (origin PERSON), so an external address is allowed; the platform channel decides whether anything leaves (mail.enabled) and keeps
 * the delivery log. The same record, template and address is sent once (idempotency key). Anything but a transmitted message is reported as not sent.
 */
@Component
public class FiMailService {
    private static final Pattern PH = Pattern.compile("\\{([A-Za-z]+)}");
    private static final Pattern ADDRESS = Pattern.compile("[^@\\s,;]+@[^@\\s,;]+\\.[^@\\s,;]+");
    private final RecordStores stores;
    private final ConfigApi config;
    private final MailApi mail;

    public FiMailService(RecordStores stores, ConfigApi config, MailApi mail) { this.stores = stores; this.config = config; this.mail = mail; }

    private static String fill(String t, Map<String, String> v) {
        Matcher m = PH.matcher(t == null ? "" : t);
        StringBuilder sb = new StringBuilder();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(v.getOrDefault(m.group(1), "")));
        m.appendTail(sb);
        return sb.toString();
    }

    public Map<String, Object> send(String kind, String number, String templateCode, String to, Principal by) {
        Doc d = stores.of("fi").find(kind, number).orElseThrow(() -> new PlatformException.NotFound("Finance record " + kind + " " + number + " does not exist."));
        if (!config.bool(FiW3Report.CFG_MAIL, d.companyCode())) throw new PlatformException.Conflict("E-mail of Finance documents is switched off (" + FiW3Report.CFG_MAIL + ").");
        Doc t = W3.ref(stores, FiW3Report.MAIL_TEMPLATE, templateCode);
        if (t == null || !"ACTIVE".equals(t.status())) throw new PlatformException.Invalid("Mail template " + templateCode + " does not exist or is switched off.");
        String only = Data.str(t.data(), "documentKind");
        if (only != null && !only.equals(kind)) throw new PlatformException.Invalid("Template " + templateCode + " is for " + only + ", not " + kind + ".");
        if (to == null || !ADDRESS.matcher(to.trim()).matches()) throw new PlatformException.Invalid("Give one e-mail address.");
        Map<String, String> v = new java.util.HashMap<>();
        v.put("number", d.number()); v.put("kind", kind); v.put("partner", d.partnerId() == null ? "" : d.partnerId()); v.put("amount", String.valueOf(d.amount())); v.put("currency", d.currency() == null ? "" : d.currency());
        v.put("date", d.docDate() == null ? "" : d.docDate().toString()); v.put("company", d.companyCode() == null ? "" : d.companyCode());
        MailResult r = mail.send(MailRequest.byPerson("FI_" + kind, List.of(to.trim()), fill(Data.str(t.data(), "subject"), v), fill(Data.str(t.data(), "body"), v), "fi." + kind, number, by.username(), null, "FI-MAIL-" + kind + "-" + number + "-" + templateCode + "-" + to.trim()));
        return Data.mapOf("sent", r.transmitted(), "status", r.status(), "detail", r.detail() == null ? "" : r.detail(), "deliveryId", r.deliveryId());
    }
}
