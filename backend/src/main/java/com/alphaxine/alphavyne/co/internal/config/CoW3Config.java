package com.alphaxine.alphavyne.co.internal.config;

import com.alphaxine.alphavyne.co.api.CoPa;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave W3 switches of Controlling. All off or empty by default: the behaviour before the wave. */
@Component
public class CoW3Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> k = new ArrayList<>();
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoW3.CFG_ORDER_TO_LEDGER, ValueType.BOOLEAN, "Controlling (CO-027): an internal order may settle to the general ledger (a settlement rule with receiver type GL naming an account-determination group, event CO_SETTLEMENT_GL). Off (default): such a rule refuses to settle. Needs Finance to map the event (A-2167).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoW3.CFG_ORDER_TO_AUC, ValueType.BOOLEAN, "Controlling (CO-027): a capex order may be capitalised to an asset under construction (a settlement rule with receiver type ASSET). Off (default): refuses. Fails closed while no fixed-asset capitalisation service is present (A-2168).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoIc.CFG_ENABLED, ValueType.BOOLEAN, "Controlling (CO-072, PS-062): intercompany recharge of cost between company codes on an agreement (posts events IC_RECHARGE_PROVIDER and IC_RECHARGE_RECEIVER and moves the cost between two cost centres). Off (default): a recharge cannot be posted. Needs Finance to map the events (A-2170).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoOverhead.CFG_ENABLED, ValueType.BOOLEAN, "Controlling (CO-021, PS-024): overhead costing: overhead rules charge a percentage of the cost collected on internal orders, cost centres and projects to the object and credit an absorbing cost centre (Controlling only, nothing is posted to the ledger). Off (default): a run cannot be posted and projects are not surcharged. No rule ships (A-2175).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoPayroll.CFG_ENABLED, ValueType.BOOLEAN, "Controlling (CO-069): the lines of a posted payroll run are transferred to cost-centre actuals by the component mapping (Controlling only; the ledger side is the payroll posting). Off (default): a transfer cannot be posted. No payroll engine ships, so nothing can be transferred until one does (A-2177).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoPayroll.CFG_WITH_LABOUR, ValueType.BOOLEAN, "Controlling (CO-069): allow the payroll cost transfer while project labour is also costed from timesheet hours (ps.labour_cost.enabled). Off (default): the transfer is refused, because the same people would be counted twice in project margin (A-2177).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoWip.CFG_ENABLED, ValueType.BOOLEAN, "Controlling (CO-036): period-end work in progress of internal orders (the cost collected and not settled), recorded per run. Off (default): a run cannot be posted (A-2178).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoWip.CFG_LEDGER, ValueType.BOOLEAN, "Controlling (CO-036): a WIP run may post the change in WIP to the ledger (events CO_WIP_BUILD and CO_WIP_RELEASE, accounts mapped by Finance). Off (default): refused (A-2178).", false));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoWip.CFG_ORDER_TYPES, ValueType.STRING, "Controlling (CO-036): order types that carry work in progress, separated by commas (CAPEX, RD, CAMPAIGN). Blank (default): none, so no WIP is calculated (A-2178).", ""));
        k.add(new ConfigKeySpec(com.alphaxine.alphavyne.co.api.CoPriceChange.CFG_ENABLED, ValueType.BOOLEAN, "Controlling (CO-073): a standard price change document may revalue existing stock when a released cost estimate changes the standard. Off (default): refused. Fails closed while Materials and Finance provide no price-change posting (A-2179).", false));
        k.add(new ConfigKeySpec(CoPa.CFG_ENABLED, ValueType.BOOLEAN, "Controlling (CO-051): profitability analysis by operating concern: transfer of sales, project and cost-centre facts, settlement of project cost to a profitability segment, and the lines these create. Off (default): nothing is created; the reports read what exists.", false));
        return k;
    }
}
