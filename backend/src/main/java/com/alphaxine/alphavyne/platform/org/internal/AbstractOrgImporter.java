package com.alphaxine.alphavyne.platform.org.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import com.alphaxine.alphavyne.platform.org.api.OrgPermissions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Shared logic of the organisation importers: validation is {@link OrgService#prepare} (the same checks as the screen), commit is {@link OrgService#create}. */
abstract class AbstractOrgImporter implements ImportHandler {
    protected final OrgService service;

    AbstractOrgImporter(OrgService service) { this.service = service; }

    @Override public String module() { return "org"; }

    @Override public String permission() { return OrgPermissions.UNIT_IMPORT; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    abstract OrgService.UnitRequest request(ImportRow r);

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        Set<String> planned = new HashSet<>();   // units created earlier in this file: a child may name them as its parent before they exist
        for (ImportRow r : rows) {
            OrgService.UnitRequest q = request(r);
            if (OrgUnitType.parse(q.type()) == null) { r.error("Type must be one of COMPANY_CODE, PLANT, STORAGE_LOCATION, COST_CENTRE, PROFIT_CENTRE."); continue; }
            try {
                service.prepare(q, cx.user());
                planned.add(OrgUnitType.parse(q.type()) + "|" + q.code());
            } catch (PlatformException e) {
                List<String> errs = new ArrayList<>(e.errors());
                String parent = q.parentCode();
                if (parent != null && (planned.contains("COMPANY_CODE|" + parent) || planned.contains("PLANT|" + parent))) {
                    errs.removeIf(m -> m.startsWith("Company code " + parent + " does not exist") || m.startsWith("Plant " + parent + " does not exist"));
                    if (errs.isEmpty() && e.status() == 422) { planned.add(OrgUnitType.parse(q.type()) + "|" + q.code()); continue; }
                }
                errs.forEach(r::error);
            }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) r.ref(service.create(request(r), cx.user()).key());
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (int i = rows.size() - 1; i >= 0; i--) {   // children before parents
            CommittedRow c = rows.get(i);
            OrgUnitType type = OrgUnitType.parse(request(new ImportRow(c.number(), c.values())).type());
            service.update(type, c.ref(), new OrgService.UnitUpdate(null, null, false), cx.user());
        }
    }
}
