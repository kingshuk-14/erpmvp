package com.alphaxine.alphavyne.plm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PlmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "plm.module.access", IMPACT_READ = "plm.impact.read", WHERE_USED_READ = "plm.whereused.read", FLOW = "plm.flow.create", BOMXTRACT_EXTRACT = "plm.bomxtract.extract", DOC_READ = "plm.document.read", STDPART_READ = "plm.stdpart.read", REQUIREMENT_READ = "plm.requirement.read", ASBUILT_READ = "plm.asbuilt.read", EFFECTIVITY_READ = "plm.effectivity.read", BASELINE_COMPARE = "plm.baseline.compare", VARIANT_CONFIGURE = "plm.varfamily.configure";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new PlmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Product Lifecycle module"), new PermissionDef(IMPACT_READ, "Run the impact analysis of an engineering change"),
                new PermissionDef(WHERE_USED_READ, "Run the where-used list of a component"), new PermissionDef(EFFECTIVITY_READ, "Look up which BOM version applies to a serial number, lot or date"), new PermissionDef(BASELINE_COMPARE, "Compare design baselines with each other and with the current released structure"), new PermissionDef(VARIANT_CONFIGURE, "Configure a variant of a product family and create its draft BOM"), new PermissionDef(FLOW, "Implement an approved engineering change (releases the new versions)"),
                new PermissionDef(BOMXTRACT_EXTRACT, "Read the product structure of a model into BOM candidates and create a draft BOM from a reviewed extraction"));
    }
}
