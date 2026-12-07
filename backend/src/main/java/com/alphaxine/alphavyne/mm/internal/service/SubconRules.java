package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Validation of subcontracting orders on save (kept apart from {@link SubcontractService}, which needs the document engine the hook is called by). */
@Component
public class SubconRules {
    public Doc beforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String fg = Data.str(d.data(), "material");
        if (Qty.milli(d.data(), "qty") <= 0) errors.add("The quantity must be greater than zero.");
        List<Map<String, Object>> lines = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            if (m.equals(fg)) errors.add("The sub-assembly " + fg + " cannot be its own component.");
            if (!seen.add(m)) errors.add("Component " + m + " is listed twice.");
            if (Qty.milli(l, "qtyPerUnit") <= 0) errors.add("Component " + m + ": quantity per unit must be greater than zero.");
            l.put("qtyPerUnitMilli", Qty.milli(l, "qtyPerUnit"));
            for (String k : new String[] {"issuedMilli", "valueIssued", "consumedMilli", "valueConsumed", "returnedMilli", "valueReturned", "writtenOffMilli", "valueWrittenOff"}) l.put(k, 0L);
            lines.add(l);
        }
        if (lines.isEmpty()) errors.add("List at least one component.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("receivedMilli", 0L);
        return d.withData(m);
    }

}
