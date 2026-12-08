package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.TaxProvider;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Records a request to an external tax service as a TAXREQ document and, only if transmission is switched on (default off), offers it to the installed adapter for that kind. The shipped adapters are
 * stubs: nothing is sent and no connection is opened, so every request ends NOT_TRANSMITTED. The summary is an internal description, not any statutory payload (approvals A-03, A-17, A-700).
 */
@Service
public class TaxProviderService {
    private final List<TaxProvider> providers;
    private final ConfigApi config;

    public TaxProviderService(List<TaxProvider> providers, ConfigApi config) {
        this.providers = providers;
        this.config = config;
    }

    public List<String> providerNames() { return providers.stream().map(p -> p.kind() + ": " + p.name()).sorted().toList(); }

    /** Fills delivery, result and the neutral summary of a TAXREQ document; the caller stores it. */
    public Doc attempt(Doc d) {
        Map<String, Object> f = d.data();
        String kind = Data.str(f, "providerKind"), status = FiTax.NOT_TRANSMITTED, result;
        String summary = "service=" + kind + "; operation=" + Data.str(f, "operation") + "; company=" + d.companyCode() + "; related=" + String.valueOf(Data.str(f, "relatedKind")) + " " + String.valueOf(Data.str(f, "relatedNumber"))
                + (Data.str(f, "note") == null ? "" : "; note=" + Data.str(f, "note"));
        TaxProvider p = providers.stream().filter(x -> x.kind().equals(kind)).findFirst().orElse(null);
        if (p != null && !p.configured()) {
            // WP-16: a placeholder adapter is reported as such whether or not transmission is switched on; the adapter is not called when it is off
            status = FiTax.NOT_CONFIGURED;
            result = config.bool(FiTax.CFG_TRANSMISSION, d.companyCode()) ? callPlaceholder(p, d, f, kind) : "NOT_CONFIGURED: no external service is connected for " + kind + "; missing approval " + p.missingApprovals() + ". Recorded only, no reference number exists.";
        } else if (!config.bool(FiTax.CFG_TRANSMISSION, d.companyCode())) {
            result = "NOT_TRANSMITTED: transmission is switched off (setting " + FiTax.CFG_TRANSMISSION + ", the default). Recorded only; nothing was sent.";
        } else if (p == null) {
            status = FiTax.NOT_CONFIGURED;
            result = "NO_ADAPTER: no adapter is installed for " + kind + " (missing approval A-17). Recorded only.";
        } else {
            try {
                TaxProvider.Result r = p.submit(new TaxProvider.Request(d.number(), kind, Data.str(f, "operation"), d.companyCode(), Data.str(f, "relatedKind"), Data.str(f, "relatedNumber"), Data.str(f, "note")));
                status = r.transmitted() ? FiTax.SENT : FiTax.NOT_TRANSMITTED;
                result = (r.detail() == null ? "" : r.detail()) + (r.reference() == null ? "" : " [reference " + r.reference() + "]");
            } catch (RuntimeException e) {
                status = FiTax.FAILED;
                result = String.valueOf(e.getMessage());
            }
        }
        return d.put("delivery", status).put("result", result).put("summary", summary);
    }

    private String callPlaceholder(TaxProvider p, Doc d, Map<String, Object> f, String kind) {
        TaxProvider.Result r = p.submit(new TaxProvider.Request(d.number(), kind, Data.str(f, "operation"), d.companyCode(), Data.str(f, "relatedKind"), Data.str(f, "relatedNumber"), Data.str(f, "note")));
        return r.detail() == null ? "NOT_CONFIGURED" : r.detail();
    }
}
