package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Flows;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Reports;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Service;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 sourcing endpoints: copy an event, the operations dashboard, spend with non-PO invoices, registration requirements and the services catalogue. */
@RestController
@RequestMapping("/api/src/b2")
public class SrcB2Controller {
    private final SrcB2Flows flows;
    private final SrcB2Service b2;
    private final SrcB2Reports reports;
    private final SrcKit kit;
    private final DocEngine engine;

    public SrcB2Controller(SrcB2Flows flows, SrcB2Service b2, SrcB2Reports reports, SrcKit kit, DocEngine engine) {
        this.flows = flows;
        this.b2 = b2;
        this.reports = reports;
        this.kit = kit;
        this.engine = engine;
    }

    public record CopyBody(String title, String docDate, String deadline) {}

    @PostMapping("/events/{number}/copy")
    @RequirePermission(SrcB2.P_COPY)
    public Doc copy(@PathVariable("number") String number, @RequestBody CopyBody b) { return flows.copyEvent(number, b.title(), b.docDate(), b.deadline(), CurrentUser.require()); }

    @GetMapping("/dashboard")
    @RequirePermission(SrcB2.P_DASHBOARD)
    public Map<String, Object> dashboard(@RequestParam(value = "from", required = false) String from, @RequestParam(value = "to", required = false) String to) {
        LocalDate t = to == null || to.isBlank() ? kit.core().today() : LocalDate.parse(to);
        return b2.dashboard(from == null || from.isBlank() ? t.minusDays(365) : LocalDate.parse(from), t);
    }

    @GetMapping("/spend")
    @RequirePermission(SrcB2.P_B2SPEND)
    public Map<String, Object> spend(@RequestParam(value = "from", required = false) String from, @RequestParam(value = "to", required = false) String to, @RequestParam(value = "groupBy", required = false) String groupBy) {
        return reports.spend(from == null || from.isBlank() ? null : LocalDate.parse(from), to == null || to.isBlank() ? null : LocalDate.parse(to), groupBy);
    }

    @GetMapping("/registrations/{number}/requirements")
    @RequirePermission(SrcB2.P_REGREQ)
    public Map<String, Object> requirements(@PathVariable("number") String number) {
        Doc reg = engine.get("src", "SUPPLIER_REG", number, CurrentUser.require());
        return b2.registrationRequirements(reg.number(), kit.onboarding());
    }

    @GetMapping("/service-catalogue")
    @RequirePermission(SrcPermissions.MODULE_ACCESS)
    public List<Map<String, Object>> serviceCatalogue() { return reports.serviceCatalogue(); }

    /** Fails closed for unknown groupings and dates (400 through the platform exception mapping). */
    static void bad(String m) { throw new PlatformException.Invalid(m); }
}
