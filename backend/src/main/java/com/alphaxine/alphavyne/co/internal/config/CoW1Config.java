package com.alphaxine.alphavyne.co.internal.config;

import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave 1 switches of Controlling. All off or empty by default. */
@Component
public class CoW1Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> k = new ArrayList<>();
        k.add(new ConfigKeySpec(CoW1.CFG_FOLLOW_FI, ValueType.BOOLEAN, "Controlling actuals follow the Finance period (CO-005): a cost-centre actual is refused when the Finance period of its date is closed or does not exist. Independent of co.period.lock_enabled. Off by default.", false));
        k.add(new ConfigKeySpec(CoW1.CFG_AVAIL_COMMITMENTS, ValueType.BOOLEAN, "Availability (CO-047, CO-025): open purchase order lines that name a cost centre count as committed and are taken off what is available. Off (default): only plan and actual are compared.", false));
        k.add(new ConfigKeySpec(CoW1.CFG_AVAIL_WARN_BP, ValueType.NUMBER, "Availability (CO-024, CO-047): a cost centre or internal order is WARN when actual (plus commitments when they count) reaches this share of its plan or budget, in basis points. NOT set by the product: 0 = no warning level.", 0L));
        k.add(new ConfigKeySpec(CoW1.CFG_AVAIL_ERROR_BP, ValueType.NUMBER, "Availability (CO-024, CO-047): OVER when the share exceeds this many basis points of the plan or budget. NOT set by the product: 0 = over means more than 10000. This level only labels the report; it blocks nothing (the order overrun block is co.order.block_overrun).", 0L));
        k.add(new ConfigKeySpec(CoW1.CFG_JOB_PERIOD_RUNS, ValueType.BOOLEAN, "Scheduled period-end runs (CO-080): the job co-period-runs starts the allocation sequences and costing runs listed in CO_SCHEDULED_RUN for the previous month. Costing runs are never released by the job. Also needs the job name co-period-runs in alphavyne.jobs.names. Off by default.", false));
        k.add(new ConfigKeySpec(CoW1.CFG_COSTRATE_CONTROL, ValueType.BOOLEAN, "Cost-rate change control (CO-075): cost and bill rates per grade can be created or changed only through a Finance master data change request (kind COST_RATE) that a second person applies; imports of new rates stay possible. Off by default: rates are maintained directly as before.", false));
        return k;
    }
}
