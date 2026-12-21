package com.alphaxine.alphavyne.co.internal.config;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave B2 switches of Controlling. All empty or off by default. */
@Component
public class CoB2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(CoB2.CFG_APPROVAL_ACTIONS, ValueType.STRING, "Approval routing (CO-075): the actions that go through the approval chain configured for their document type, comma separated, from ALLOCRUN.execute, INTORDER.settle, COSTESTIMATE.release. With no chain configured the action runs at once. Blank (default): direct.", ""),
                new ConfigKeySpec(CoB2.CFG_JOB_ALLOC, ValueType.BOOLEAN, "Scheduled allocation (CO-080): the job runs the allocation cycles listed in CO_SCHEDULED_CYCLE for the company code, for the previous month. Also needs the job name co-allocation-run in alphavyne.jobs.names. Off by default.", false),
                new ConfigKeySpec(CoB2.CFG_PA_REVENUE_ACCOUNTS, ValueType.STRING, "Profitability reconciliation (CO-052): the ledger income accounts that hold sales revenue, comma separated. Blank (default): every income account.", ""),
                new ConfigKeySpec(CoB2.CFG_PA_TOLERANCE, ValueType.NUMBER, "Profitability reconciliation (CO-052): a difference up to this many minor units counts as matched. NOT set by the product: 0 = exact.", 0L));
    }
}
