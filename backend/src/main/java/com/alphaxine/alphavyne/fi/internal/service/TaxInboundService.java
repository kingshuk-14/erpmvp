package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.InboundBookLookup;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Inbound tax documents (an e-way bill or e-invoice reference received from a supplier) are typed in by a person and compared with what is booked, by the supplier and the supplier's document number.
 * Nothing is validated against any government portal and no number format is checked: the reference is free text (approvals A-03, A-17, A-700).
 */
@Service
public class TaxInboundService {
    static final List<String> SYSTEM_FIELDS = List.of("reconcileResult", "matchedKind", "matchedNumber", "differences", "matchNote", "waiveReason");
    private final List<InboundBookLookup> lookups;
    private final ConfigApi config;

    public TaxInboundService(List<InboundBookLookup> lookups, ConfigApi config) {
        this.lookups = lookups;
        this.config = config;
    }

    Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String vu = Data.str(d.data(), "validUntil");
        if (vu != null && LocalDate.parse(vu).isBefore(LocalDate.parse(Data.str(d.data(), "docDate")))) errors.add("Valid until is before the document date.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        SYSTEM_FIELDS.forEach(m::remove);   // the result fields are set only by the actions
        return d.withData(m);
    }

    Doc onTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (action) {
            case "reconcile" -> reconcile(d);
            case "match" -> d.put("reconcileResult", "MANUAL_MATCH").put("matchedKind", Data.str(p, "matchedKind")).put("matchedNumber", Data.str(p, "matchedNumber")).put("matchNote", Data.str(p, "note") + " (" + by.username() + ")").put("differences", "");
            case "waive" -> d.put("waiveReason", Data.str(p, "reason") + " (" + by.username() + ")");
            default -> d;
        };
    }

    /** Compares the captured amounts with the booked document of the same supplier and supplier document number. */
    Doc reconcile(Doc d) {
        String company = d.companyCode(), ref = Data.str(d.data(), "supplierDocument");
        long tol = config.number(FiTax.CFG_RECON_TOLERANCE, company);
        List<InboundBookLookup.Booked> found = new ArrayList<>();
        for (InboundBookLookup l : lookups) {
            Optional<InboundBookLookup.Booked> b = l.find(company, d.partnerId(), ref);
            b.ifPresent(found::add);
        }
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.remove("matchedKind"); m.remove("matchedNumber"); m.remove("matchNote");
        List<String> diffs = new ArrayList<>();
        String result;
        if (found.isEmpty()) {
            result = "NOT_IN_BOOKS";
            diffs.add("No booked document of supplier " + d.partnerId() + " carries the supplier document number " + ref + " in company " + company + ".");
        } else if (found.size() > 1) {
            result = "MISMATCH";
            diffs.add(found.size() + " booked documents carry supplier document number " + ref + "; reconcile it by hand.");
        } else {
            InboundBookLookup.Booked b = found.get(0);
            m.put("matchedKind", b.documentKind());
            m.put("matchedNumber", b.documentNumber());
            if (!b.currency().equals(d.currency())) diffs.add("Currency: captured " + d.currency() + ", booked " + b.currency() + ".");
            long net = Data.lng(d.data(), "netAmount"), tax = Data.lng(d.data(), "taxAmount");
            if (Math.abs(net - b.netMinor()) > tol) diffs.add("Net amount: captured " + net + ", booked " + b.netMinor() + " (minor units).");
            if (Math.abs(tax - b.taxMinor()) > tol) diffs.add("Tax amount: captured " + tax + ", booked " + b.taxMinor() + " (minor units).");
            if (!"POSTED".equals(b.status())) diffs.add("The booked document " + b.documentNumber() + " is " + b.status() + ", not posted.");
            result = diffs.isEmpty() ? "MATCHED" : "MISMATCH";
        }
        m.put("reconcileResult", result);
        m.put("differences", String.join("\n", diffs));
        return d.withData(m);
    }
}
