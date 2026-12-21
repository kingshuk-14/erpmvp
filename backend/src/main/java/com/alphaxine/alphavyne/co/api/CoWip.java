package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * CO-036 period-end work in progress on internal orders: the cost an order has collected and not settled at the period end is its WIP. A run records the WIP per order and, only when the ledger switch is on, posts the change
 * since the previous run (event CO_WIP_BUILD for an increase, CO_WIP_RELEASE for a decrease; Finance maps the accounts, none ship: A-2178). Order types that carry WIP are a setting (blank = none, nothing is calculated).
 * Not built: scrap, WIP variance and settlement of WIP for production orders (manufacturing, low impact for an IT services company). Off by default.
 */
public final class CoWip {
    private CoWip() {}

    public static final String RUN = "CO_WIP_RUN";
    public static final String CFG_ENABLED = "co.wip.enabled", CFG_LEDGER = "co.wip.ledger_enabled", CFG_ORDER_TYPES = "co.wip.order_types";
    public static final String P_READ = "co.wip.read";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_READ, "View the work in progress of internal orders at a period end (what a WIP run would record and post)")); }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("co", RUN, "WIP run").prefix("WIP").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Period end (WIP is the cost collected and not settled up to and including this date)", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(Field.enumOf("toLedger", "Post the change to the ledger (needs co.wip.ledger_enabled and the events mapped)", false, "NO", "YES")).field(new Field("totalWip", "WIP at the period end (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Record the WIP (and post the change when the ledger is chosen; goes through the approval chain configured for WIP run, if any)", List.of("DRAFT"), "POSTED", "co.wiprun.post", true))
                .transition(new Transition("reverse", "Reverse the run (only the latest posted run)", List.of("POSTED"), "REVERSED", "co.wiprun.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
