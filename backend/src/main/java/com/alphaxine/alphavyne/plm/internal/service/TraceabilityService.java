package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Requirement approval and the validation of traceability links (PLM-006): a link points at a design element or at test evidence that really exists. Existence is read from the owning module's store; the matrix itself is read as the caller through the document engine. */
@Service
public class TraceabilityService {
    private final RecordStores stores;

    public TraceabilityService(RecordStores stores) { this.stores = stores; }

    public Doc linkBeforeSave(Doc d, boolean creating) {
        if (!creating) return d;
        Doc rq = stores.of("plm").find(PlmDocTypes.REQUIREMENT, Data.str(d.data(), "requirement")).orElseThrow(() -> new PlatformException.Invalid("Requirement " + Data.str(d.data(), "requirement") + " does not exist."));
        if ("WITHDRAWN".equals(rq.status())) throw new PlatformException.Invalid("Requirement " + rq.number() + " is withdrawn; links cannot be added.");
        String module = Data.str(d.data(), "module"), kind = Data.str(d.data(), "docKind"), number = Data.str(d.data(), "docNumber");
        Doc target;
        try { target = stores.of(module).find(kind, number).orElse(null); }
        catch (RuntimeException e) { throw new PlatformException.Invalid("Module " + module + " is not available here."); }
        if (target == null) throw new PlatformException.Invalid(module + " " + kind + " " + number + " does not exist.");
        for (Doc o : stores.of("plm").list(RecordStore.Query.of(PlmDocTypes.TRACELINK).status("ACTIVE").data("requirement", rq.number()).limit(500)))
            if (Data.str(o.data(), "role").equals(Data.str(d.data(), "role")) && module.equals(Data.str(o.data(), "module")) && kind.equals(Data.str(o.data(), "docKind")) && number.equals(Data.str(o.data(), "docNumber")))
                throw new PlatformException.Conflict("This link already exists (" + o.number() + ").");
        return d;
    }

    public Doc linkAct(Doc d, String action, Map<String, Object> p, Principal by) {
        return "remove".equals(action) ? d.put("removedReason", Data.str(p, "reason")).put("removedBy", by.username()) : d;
    }

    public Doc requirementAct(Doc d, String action, Map<String, Object> p, Principal by) {
        return "withdraw".equals(action) ? d.put("withdrawnReason", Data.str(p, "reason")) : d;
    }
}
