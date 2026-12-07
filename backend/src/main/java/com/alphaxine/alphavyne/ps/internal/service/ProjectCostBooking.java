package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectBooking;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * A goods issue to a project becomes a project cost booking on the WBS element it names (MM-014, CO-007): the same document and rules as a cost booked by hand
 * (released project, same company and currency, leaf element, stage gates, budget control) and the same posting to Controlling on the project's cost centre, in the transaction
 * of the goods issue. The ledger was already posted by the issue. The budget block cannot park a physical issue: when the booking would be blocked the issue is refused,
 * so the project controller must first release budget (change order) or switch the block off (configuration ps.budget.block_overrun).
 */
@Component
public class ProjectCostBooking implements CostObjectBooking {
    public static final String COST_ELEMENT = "MATERIAL_CONSUMPTION";
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final ProjectService projects;

    public ProjectCostBooking(RecordStores stores, NumberingApi numbering, ProjectService projects) { this.stores = stores; this.numbering = numbering; this.projects = projects; }

    @Override public String type() { return "PROJECT"; }

    @Override
    public void precheck(String companyCode, String project, String wbs) {
        new ProjectCostObject(stores).validate(project, companyCode);
        if (wbs == null || wbs.isBlank()) throw new PlatformException.Invalid("An issue to project " + project + " needs the WBS element it is charged to.");
        Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, project).orElseThrow();
        Map<String, Object> el = Data.lines(prj.data()).stream().filter(l -> wbs.equals(Data.str(l, "wbs"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("WBS element " + wbs + " is not in project " + project + "."));
        if (!Data.bool(el, "leaf")) throw new PlatformException.Invalid("WBS element " + wbs + " has children; issue to a leaf element.");
    }

    @Override
    public void book(Booking b, Principal by) {
        if (b.wbs() == null || b.wbs().isBlank()) throw new PlatformException.Invalid("An issue to project " + b.costObject() + " needs the WBS element it is charged to.");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("project", b.costObject()); data.put("wbs", b.wbs()); data.put("companyCode", b.companyCode()); data.put("postingDate", b.date().toString()); data.put("amount", b.value()); data.put("currency", b.currency());
        data.put("costElement", COST_ELEMENT); data.put("description", b.text()); data.put("source", "MM " + b.reference());
        Instant now = Instant.now();
        Doc probe = new Doc(0, PsDocTypes.COST, null, b.companyCode(), "POSTED", null, b.date(), b.currency(), b.value(), data, by.username(), now, by.username(), now, 0);
        Doc checked = projects.costBeforeSave(probe, by);
        if (!"POSTED".equals(checked.status()))
            throw new PlatformException.Invalid("The issue would exceed the budget of WBS element " + b.wbs() + " of project " + b.costObject() + " (booked " + Data.lng(checked.data(), "actualAfter") + " against " + Data.lng(checked.data(), "budgetAtBooking") + "); change the budget or switch off the overrun block first.");
        String number = numbering.next("PS_" + PsDocTypes.COST, "*", 0);
        Doc saved = stores.of("ps").insert(new Doc(0, PsDocTypes.COST, number, checked.companyCode(), "POSTED", null, checked.docDate(), checked.currency(), checked.amount(), checked.data(), by.username(), now, by.username(), now, 0));
        projects.costPosted(saved, by.username());
    }
}
