package com.alphaxine.alphavyne.plm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W4 switches of Product Lifecycle. All off by default: with every one off, BOMs, routings and documents behave exactly as before the wave. */
@Component
public class PlmW4Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PlmW4.CFG_BOM_EXT, ValueType.BOOLEAN, "BOM extensions (PLM-R02, R04, R05, R07, R08): usage (sales, costing), item categories, phantom assemblies, validity per item, operation assignment, back-flush. SALES and COSTING BOMs are never used by planning. Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_ALTERNATIVES, ValueType.BOOLEAN, "Alternative BOMs (PLM-R03): several released BOMs for one product and plant told apart by an alternative number and a lot-size range; a release supersedes only the same alternative. Planning keeps using the lowest alternative until it is wired to the lot-size selection (see notes). Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_BOM_TOOLS, ValueType.BOOLEAN, "BOM copy and mass replacement (PLM-R10): creates draft BOMs only; nothing is released by the tool. Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_ROUTING_EXT, ValueType.BOOLEAN, "Routing extensions (PLM-R15, R17): queue, wait and move minutes, control key, inspection plan link, lead-time report. Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_DOCLINKS, ValueType.BOOLEAN, "Document links (PLM-R27): controlled documents linked to materials, BOMs, routings, changes, equipment, projects and inspection plans. Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_DOC_CLASSES, ValueType.BOOLEAN, "Document classification (PLM-R28): a class and characteristics on controlled documents, checked against the class and searchable. Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_CHECKOUT, ValueType.BOOLEAN, "Document check-out (PLM-R29): a checked-out draft document can only be changed by the person who checked it out. Off by default.", false),
                new ConfigKeySpec(PlmW4.CFG_DOC_SCOPE, ValueType.BOOLEAN, "Authorisation by document class (PLM-R43): a controlled document is visible only to users whose DOC_CLASS organisation scope contains its class (fails closed: a user without the scope sees no document). Off by default.", false));
    }
}
