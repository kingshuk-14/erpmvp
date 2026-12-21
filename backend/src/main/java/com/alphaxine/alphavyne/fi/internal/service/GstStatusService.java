package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** What the GST screens show first (A-1303): the switch, the sign-off, how much is loaded, and what would make a determination refuse. Reads only. */
@Service
public class GstStatusService {
    private final RecordStores stores;
    private final GstService gst;
    private final TaxService tax;

    public GstStatusService(RecordStores stores, GstService gst, TaxService tax) { this.stores = stores; this.gst = gst; this.tax = tax; }

    private List<Doc> active(String kind) { return stores.of("fi").list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(100_000)); }

    public Map<String, Object> status(String company) {
        Map<String, Object> m = new LinkedHashMap<>();
        GstService.Signoff s = gst.signoff(company);
        m.put("company", company); m.put("enabled", gst.enabled(company)); m.put("rulesSigned", s.signed()); m.put("signedBy", s.by()); m.put("signedOn", s.on()); m.put("signoffProblem", s.problem());
        Map<String, Object> counts = new LinkedHashMap<>();
        for (String k : List.of(FiGst.GST_STATE, FiGst.GST_REGISTRATION, FiGst.GST_PARTY, FiGst.GST_HSN, FiGst.GST_HSN_TAX, FiGst.GST_ITEM, FiGst.GST_POS_RULE, FiGst.GST_RCM_RULE, FiGst.GST_ITC_RULE, FiTax.TAX_CODE, FiTax.TAX_RULE)) counts.put(k, active(k).size());
        m.put("loaded", counts);
        m.put("findings", findings(company));
        m.put("note", "No rate, code, state or rule ships with the product; everything is loaded by you and signed off by your tax adviser (A-1303). e-invoice, e-way bill and returns are Phase 2.");
        return m;
    }

    public List<TaxService.Finding> findings(String company) {
        List<TaxService.Finding> out = new ArrayList<>(tax.check());
        if (active(FiGst.GST_STATE).isEmpty()) out.add(new TaxService.Finding("INFO", "-", "No GST state codes are loaded."));
        if (active(FiGst.GST_REGISTRATION).stream().noneMatch(r -> company.equals(Data.str(r.data(), "companyCode")))) out.add(new TaxService.Finding("WARNING", company, "Company " + company + " has no GST registration (business place)."));
        if (active(FiGst.GST_POS_RULE).isEmpty()) out.add(new TaxService.Finding("WARNING", "-", "No place-of-supply rule is loaded: a determination will refuse."));
        List<Doc> hsnTax = active(FiGst.GST_HSN_TAX);
        for (Doc h : active(FiGst.GST_HSN)) if (hsnTax.stream().noneMatch(x -> h.number().equals(Data.str(x.data(), "hsn")))) out.add(new TaxService.Finding("WARNING", h.number(), "HSN/SAC " + h.number() + " has no rate row (tax code): a line with it is refused unless the line names a tax code."));
        GstService.Signoff s = gst.signoff(company);
        if (gst.enabled(company) && !s.signed()) out.add(new TaxService.Finding("ERROR", company, "The determination is switched on but the rules are not signed (" + s.problem() + "): every document is refused."));
        return out;
    }
}
