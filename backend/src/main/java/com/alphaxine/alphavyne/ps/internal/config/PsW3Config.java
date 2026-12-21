package com.alphaxine.alphavyne.ps.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.util.List;
import org.springframework.stereotype.Component;

/** Gap wave W3 switches of the Project System. All off or empty by default: the behaviour before the wave. */
@Component
public class PsW3Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(PsW3.CFG_FX_MARGIN, ValueType.BOOLEAN, "Projects (PS-031): the project result (invoiced value less posted cost) can be shown in a second currency, at the rate of each document date and at the report date, with the difference. Off (default): the report refuses. A missing rate is reported, never guessed (A-2173).", false),
                new ConfigKeySpec(PsW3.CFG_FX_RATE_TYPE, ValueType.STRING, "Projects (PS-031): exchange-rate type used by the project result in a second currency. Blank = the standard type M. Which type the group uses is a Finance decision (A-2173).", ""),
                new ConfigKeySpec(PsW3.CFG_CROSS_RECHARGE, ValueType.BOOLEAN, "Projects (PS-062): propose intercompany recharge drafts (CO-072) for project labour done by employees of another company code than the project's. Off (default): the report still lists the hours, no draft is created. Hours of an employee whose home company is not known are listed and never recharged (A-2172).", false),
                new ConfigKeySpec(PsW3.CFG_BILL_CORRECTIONS, ValueType.BOOLEAN, "Projects (PS-030): credit notes against project invoices, refund of an unrecovered advance and correction of a wrongly invoiced milestone on the billing plan. A credit is a memo request in Sales (maker-checker, tax entered not calculated); the plan changes only once Sales has released the memo. Off (default): the actions refuse (A-2169).", false),
                new ConfigKeySpec(PsW3.CFG_SETTLEMENT, ValueType.BOOLEAN, "Projects (PS-034): settlement runs of project cost to the receivers of the settlement rules (cost centre, internal order, profitability segment; G/L and asset by their own switches). Off (default): nothing is settled.", false),
                new ConfigKeySpec(PsW3.CFG_SETTLE_GL, ValueType.BOOLEAN, "Projects (PS-034): a settlement rule may name a G/L receiver; the settlement posts event PS_SETTLEMENT_GL (receiver account by settlement category, credit to the project cost clearing key). Needs the event and its account keys mapped in account determination. Approval A-2160. Off (default): refused.", false),
                new ConfigKeySpec(PsW3.CFG_SETTLE_ASSET, ValueType.BOOLEAN, "Projects (PS-034, CO-046): a settlement rule may name an asset or asset under construction; capitalisation goes through Fixed Assets and is refused while that port is not available. Off (default): refused.", false),
                new ConfigKeySpec(PsW3.CFG_SETTLE_BEFORE_CLOSE, ValueType.BOOLEAN, "Projects (PS-034): closing a project is blocked while it has unsettled cost (close check UNSETTLED_COST). Off (default): the check is not run.", false),
                new ConfigKeySpec(PsW3.CFG_SETTLE_ELEMENT, ValueType.STRING, "Projects (PS-034): cost element of the credit a settlement posts at the project cost centre. Blank = SETTLEMENT_SENT. It must exist in the cost element master when co.costelement.enforce is on.", ""));
    }
}
