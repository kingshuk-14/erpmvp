package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataPermissions;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Material;
import com.alphaxine.alphavyne.platform.migration.api.CommittedRow;
import com.alphaxine.alphavyne.platform.migration.api.ImportColumn;
import com.alphaxine.alphavyne.platform.migration.api.ImportContext;
import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.migration.api.ImportRow;
import com.alphaxine.alphavyne.platform.migration.api.RollbackSupport;
import java.util.List;
import org.springframework.stereotype.Component;

/** The material master (client level). Plant and valuation data come with the MATERIAL_PLANT importer of Materials Management. */
@Component
public class MaterialImporter implements ImportHandler {
    private final MasterDataService service;

    public MaterialImporter(MasterDataService service) { this.service = service; }

    @Override public String code() { return "MATERIAL"; }

    @Override public String module() { return "masterdata"; }

    @Override public String title() { return "Materials"; }

    @Override public String description() {
        return "One row per material. Units of measure must exist in master data. Plant-level valuation setup is a separate importer (MATERIAL_PLANT). Rolling a batch back switches the materials off; their numbers stay used.";
    }

    @Override public int order() { return 30; }

    @Override public List<ImportColumn> columns() {
        return List.of(ImportColumn.req("legacyId", "Legacy id", "The material number in the old system (unique, stable)", "MAT-0001"),
                ImportColumn.req("description", "Description", "Material description", "Steel plate 10mm (demo)"),
                ImportColumn.req("materialType", "Material type", "RAW, SEMI, FINISHED, TRADED, SERVICE or MRO", "RAW"),
                ImportColumn.req("baseUom", "Base unit", "Unit of measure code that exists in master data", "KG"));
    }

    @Override public List<String> keyColumns() { return List.of("legacyId"); }

    @Override public String permission() { return MasterDataPermissions.IMPORT_RUN; }

    @Override public RollbackSupport rollbackSupport() { return RollbackSupport.DEACTIVATE; }

    private static MasterDataService.MaterialRequest request(ImportRow r) {
        return new MasterDataService.MaterialRequest(r.get("description"), r.get("materialType").toUpperCase(java.util.Locale.ROOT), r.get("baseUom"), null, null);
    }

    @Override
    public void validate(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) {
            try { service.checkNewMaterial(request(r)); }
            catch (PlatformException e) { e.errors().forEach(r::error); continue; }
            for (Material m : service.materials(r.get("description"), 5)) {
                if (m.description().equalsIgnoreCase(r.get("description").trim())) { r.warning("A material with the description '" + m.description() + "' already exists (" + m.number() + "): check for a duplicate."); break; }
            }
        }
    }

    @Override
    public void commit(ImportContext cx, List<ImportRow> rows) {
        for (ImportRow r : rows) r.ref(service.createMaterial(request(r), cx.user().username()).number());
    }

    @Override
    public void rollback(ImportContext cx, List<CommittedRow> rows) {
        for (CommittedRow c : rows) {
            Material m = service.materials(c.ref(), 5).stream().filter(x -> x.number().equals(c.ref())).findFirst().orElseThrow();
            service.updateMaterial(c.ref(), new MasterDataService.MaterialRequest(m.description(), null, null, false, null), cx.user().username());
        }
    }
}
