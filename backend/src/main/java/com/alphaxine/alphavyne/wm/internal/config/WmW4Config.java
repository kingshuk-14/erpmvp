package com.alphaxine.alphavyne.wm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.wm.api.WmW4;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W4 switches of Warehouse Management. All off by default: with every one off, bins, tasks, putaway and picking behave exactly as before the wave. */
@Component
public class WmW4Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(WmW4.CFG_MASTER, ValueType.BOOLEAN, "Warehouse master data (WM-R01, R02, R03, R31): every bin belongs to a warehouse number that manages its plant and storage location; sections, bin types and coordinates; separate blocks for putaway and for removal. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_LOAD, ValueType.BOOLEAN, "Load check (WM-R05): a bin with a largest weight or volume (its own or from its bin type) takes no task that would exceed it; the weight and volume of the material come from the material logistics data and a material without them is refused. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_PUTAWAY_RULES, ValueType.BOOLEAN, "Putaway rules by material (WM-R08, R11): the storage types a material is searched in, in order; hazardous material only where hazardous storage is allowed; ABC class matched to the ABC zone of the storage section. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_REMOVAL_RULES, ValueType.BOOLEAN, "Removal rules by material (WM-R13): LIFO or smallest quantity first, set on the material logistics data, replace the storage type's strategy for that material. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_PICK_DIFF, ValueType.BOOLEAN, "Pick differences (WM-R18): a pick can be confirmed with a shortfall; the quantity found moves, the difference and its reason are recorded and the bin is marked for a recount. Nothing is posted. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_TRANSFER_REQ, ValueType.BOOLEAN, "Transfer requirements (WM-R20, R21): a requirement queue that creates transfer tasks and closes when they are confirmed. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_LOADING, ValueType.BOOLEAN, "Loading, doors and staging areas (WM-R06, R34): a loading document with a door slot and a staging area; loaded only when every pick of the delivery is confirmed. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_COUNT_FREEZE, ValueType.BOOLEAN, "Count freeze (WM-R28): a bin frozen for counting takes no putaway, pick or transfer in or out until released. Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_ABC_COUNT, ValueType.BOOLEAN, "ABC cycle counting (WM-R27): the count-due list uses the interval of the ABC class of the materials in the bin (the shortest wins). Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_COUNT_A, ValueType.NUMBER, "ABC cycle counting: days between counts of a bin holding class A material", 30L),
                new ConfigKeySpec(WmW4.CFG_COUNT_B, ValueType.NUMBER, "ABC cycle counting: days between counts of a bin holding class B material", 90L),
                new ConfigKeySpec(WmW4.CFG_COUNT_C, ValueType.NUMBER, "ABC cycle counting: days between counts of a bin holding class C material or material without a class", 180L),
                new ConfigKeySpec(WmW4.CFG_TYPE_SCOPE, ValueType.BOOLEAN, "Authorisation by storage type (WM-R51): bins and tasks are visible only to users whose STORAGE_TYPE organisation scope contains the storage type (fails closed: a user without the scope sees none). Off by default.", false),
                new ConfigKeySpec(WmW4.CFG_STUCK_HOURS, ValueType.NUMBER, "Warehouse monitor: an open task older than this many hours is reported as stuck (the monitor only reads; 0 = never)", 24L));
    }
}
