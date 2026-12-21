package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataPermissions;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import java.util.List;
import org.springframework.stereotype.Component;

/** Mass change of existing materials (MM-005): description and active flag only. The material type and base unit cannot be changed once a material exists, because stock and valuation depend on them. */
@Component
public class MaterialChangeImporter implements ImportHandler {
    private final MasterDataService service;

    public MaterialChangeImporter(MasterDataService service) { this.service = service; }

    @Override public String code() { return "MATERIAL_CHANGE"; }
    @Override public String module() { return "masterdata"; }
    @Override public String title() { return "Material mass change (description, active)"; }
    @Override public String description() { return "One row per existing material: a new description and/or switch the material off or on. Material type and base unit cannot be changed here (stock and valuation depend on them). Rolling a batch back is not supported; load the previous values to undo it."; }
    @Override public int order() { return 31; }
    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("material", "Material", "Material number, or the legacy id used in the MATERIAL import", "MAT-0001"), ImportColumn.opt("description", "New description", "Blank = unchanged", ""), ImportColumn.opt("active", "Active", "true or false; blank = unchanged", ""));
    }
    @Override public List<String> keyColumns() { return List.of("material", "description", "active"); }
    @Override public String permission() { return MasterDataPermissions.IMPORT_RUN; }

    private String number(ImportContext cx, ImportRow r) { return cx.resolve("MATERIAL", r.get("material")).orElse(r.get("material")); }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            if (r.opt("description") == null && r.opt("active") == null) r.error("Give a new description, an active flag, or both.");
            if (r.opt("active") != null && !List.of("true", "false").contains(r.get("active").toLowerCase(java.util.Locale.ROOT))) r.error("Active must be true or false.");
            if (r.opt("description") != null && r.get("description").length() > 200) r.error("The description is longer than 200 characters.");
            if (service.materials(number(cx, r), 5).stream().noneMatch(m -> m.number().equals(number(cx, r)))) r.error("Material " + r.get("material") + " does not exist.");
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            String n = number(cx, r);
            var cur = service.materials(n, 5).stream().filter(m -> m.number().equals(n)).findFirst().orElseThrow();
            service.updateMaterial(n, new MasterDataService.MaterialRequest(r.opt("description") != null ? r.get("description") : cur.description(), cur.materialType(), cur.baseUom(),
                    r.opt("active") == null ? null : Boolean.parseBoolean(r.get("active").toLowerCase(java.util.Locale.ROOT)), null), cx.user().username());
            r.ref(n);
        }
    }
}
