package com.alphaxine.alphavyne.src.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.src.api.SrcW3;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W3 switches of Sourcing. All off by default. */
@Component
public class SrcW3Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SrcW3.CFG_REVISIONS, ValueType.BOOLEAN, "Bid revision (SRC-006): while an event is open a supplier may submit a revision of its bid (field revisionOf); submitting it withdraws the earlier bid and keeps it as history. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_ALTERNATIVES, ValueType.BOOLEAN, "Alternative bids (SRC-006): a supplier may submit alternative offers next to its main bid (field alternativeOf). Each is compared like a bid of its own. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_TASK_DEPS, ValueType.BOOLEAN, "Dependencies between sourcing tasks (SRC-002): a task cannot be marked done before the tasks it depends on; a circle is refused. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_CHANGES, ValueType.BOOLEAN, "Supplier change requests (SRC-023): profile, contact, bank and tax changes are requested, verified and approved by a different person; the approved request is recorded and an event is published. The master data is not changed by the system. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_BANK_CALLBACK, ValueType.BOOLEAN, "A bank or tax change request is approved only after a call-back verification has been recorded. Needs src.w3.supplier_changes. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_TECH_MASK, ValueType.BOOLEAN, "Technical-stage hiding of bids (SRC-007): in a sealed two-envelope event whose technical envelope is open and commercial envelope is not, bids are readable by holders of src.rfq.technical_view with every price masked. Needs src.b2.sealed_bids. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_CHANGE_APPLY, ValueType.BOOLEAN, "An approved supplier change request is applied to the master data of the supplier (SRC-023) for the fields the system may change (name, e-mail, phone). Bank and tax fields are never applied by the system. Needs src.w3.supplier_changes. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_FILES, ValueType.BOOLEAN, "File upload on bids and supplier documents through the file storage of the platform (SRC-019, SRC-031). Refused while no storage is available. Off by default.", false),
                new ConfigKeySpec(SrcW3.CFG_EXACT_MAX, ValueType.NUMBER, "Largest number of suppliers the exact award optimiser takes (it tries combinations of suppliers); 0 = 20.", 0));
    }
}
