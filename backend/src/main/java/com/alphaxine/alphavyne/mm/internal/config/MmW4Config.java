package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.api.MmW4;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W4 switches of Materials. All off by default. */
@Component
public class MmW4Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(MmW4.CFG_MATERIAL_EXT, ValueType.BOOLEAN, "Material master extension (MM-001): the GTIN of a material extension record is checked (digits, length, check digit, unique). Off by default (A-2410).", false),
                new ConfigKeySpec(MmW4.CFG_SERVICE_MASTER, ValueType.BOOLEAN, "Service master (MM-050): every line of a service entry sheet must name an active service of the service master; the unit and the per-sheet limit of the service are checked. Off by default (A-2411).", false),
                new ConfigKeySpec(MmW4.CFG_ERS, ValueType.BOOLEAN, "Evaluated receipt settlement (MM-081): DRAFT vendor invoices from posted goods receipts of the vendors in Reference data, Evaluated receipt settlement vendors. Nothing is posted; the invoice verification posts the draft. Off by default (A-2412, A-1506).", false),
                new ConfigKeySpec(MmW4.CFG_REVAL_PROPOSAL, ValueType.BOOLEAN, "Revaluation proposal (MM-069): a DRAFT revaluation document from the reference prices of Reference data, Revaluation reference prices. Off by default (A-2413).", false),
                new ConfigKeySpec(MmW4.CFG_REVAL_THRESHOLD_BP, ValueType.NUMBER, "Revaluation proposal: a material is proposed only when its reference price differs from the current unit value by at least this many basis points. 0 = any difference.", 0L),
                new ConfigKeySpec(MmW4.CFG_SIMULATE, ValueType.BOOLEAN, "Movement simulation (MM-070): ask Finance whether a movement type posts for a material, without posting. Off by default (A-2414).", false));
    }
}
