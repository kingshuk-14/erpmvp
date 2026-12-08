package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.api.PostingResult;
import com.alphaxine.alphavyne.hcm.api.PayrollEngine;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Payroll STRUCTURE only (HCM-024, 025). Pay groups, empty rule-set shells and payroll runs exist so that a signed-off engine can be plugged in; nothing here calculates a
 * salary, a deduction, a contribution or a tax. A run refuses to calculate unless (a) a PayrollEngine other than the placeholder is installed and (b) the pay group's country has an
 * active rule set that someone has signed off. Posting turns result lines that an engine produced into one PAYROLL_POSTING request through fi.api.PostingApi (accounts come
 * from FI determination, amounts from the engine); the run keeps the FI document number. Cost-centre allocation in the ledger and CO is not built (A-606).
 */
@Service
public class PayrollService implements KindService {
    private final HcmCore core;
    private final List<PayrollEngine> engines;
    private final PostingApi posting;
    private final boolean dev;

    /** @param profiles {@code spring.profiles.active}: only the {@code dev} profile may create a pay run while just the placeholder engine is installed (WP-16, A-606; no profile counts as production). */
    public PayrollService(HcmCore core, List<PayrollEngine> engines, PostingApi posting, @Value("${spring.profiles.active:}") String profiles) {
        this.core = core; this.engines = engines; this.posting = posting;
        this.dev = profiles != null && java.util.Arrays.stream(profiles.split(",")).map(String::trim).anyMatch("dev"::equals);
    }

    @Override public Set<String> kinds() { return Set.of(PAYRUN); }

    private PayrollEngine engine() { return engines.stream().filter(PayrollEngine::available).findFirst().orElse(null); }

    private Doc group(Doc run) { return core.ref(R_PAY_GROUP, Data.str(run.data(), "payGroup")).orElseThrow(() -> new PlatformException.Invalid("Pay group " + Data.str(run.data(), "payGroup") + " does not exist.")); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        if (creating && !dev && engine() == null)
            throw new PlatformException.Conflict("Pay runs cannot be created in production: only the placeholder payroll engine is installed (payroll is not part of the pilot; structure acceptance A-606, signed-off engine A-20).");
        List<String> errors = new ArrayList<>();
        group(d);
        LocalDate from = HcmCore.date(Data.str(d.data(), "periodStart")), to = HcmCore.date(Data.str(d.data(), "periodEnd"));
        if (to.isBefore(from)) errors.add("The period ends before it starts.");
        String type = Data.str(d.data(), "runType"), retro = Data.str(d.data(), "retroFrom");
        if ("RETROACTIVE".equals(type)) {
            if (retro == null) errors.add("A retroactive run needs the date to recalculate from.");
            else if (!HcmCore.date(retro).isBefore(from)) errors.add("Recalculate from a date before the period start.");
        } else if (retro != null) errors.add("Only retroactive runs recalculate from an earlier date.");
        if ("REGULAR".equals(type)) for (Doc o : core.byField(PAYRUN, "payGroup", Data.str(d.data(), "payGroup")))
            if (!o.number().equals(d.number()) && "REGULAR".equals(Data.str(o.data(), "runType")) && !"CANCELLED".equals(o.status()) && !LocalDate.parse(Data.str(o.data(), "periodStart")).isAfter(to) && !LocalDate.parse(Data.str(o.data(), "periodEnd")).isBefore(from))
                errors.add("Regular run " + o.number() + " already covers part of that period; use an off-cycle or retroactive run.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "calculate": return calculate(d, by);
            case "approve":
                if (by.username().equals(Data.str(d.data(), "calculatedBy"))) throw new PlatformException.Forbidden("The results must be approved by someone other than the person who calculated them.");
                return d.put("approvedBy", by.username());
            case "post": return post(d, by);
            default: return d;
        }
    }

    private Doc calculate(Doc d, Principal by) {
        PayrollEngine e = engine();
        if (e == null) throw new PlatformException.Conflict("No payroll engine is installed. Payroll calculation needs a signed-off statutory specification (approval A-20); AlphaVyne ships the structure only.");
        Doc g = group(d);
        LocalDate end = LocalDate.parse(Data.str(d.data(), "periodEnd"));
        boolean signed = core.refs(R_PAY_RULESET).stream().anyMatch(r -> Data.str(g.data(), "country").equalsIgnoreCase(Data.str(r.data(), "country")) && Data.str(r.data(), "signedOffBy") != null && Data.str(r.data(), "signedOffOn") != null
                && !LocalDate.parse(Data.str(r.data(), "effectiveFrom")).isAfter(end));
        if (!signed) throw new PlatformException.Conflict("No signed-off payroll rule set is in force for country " + Data.str(g.data(), "country") + " on " + end + ".");
        List<PayrollEngine.ResultLine> lines = e.calculate(new PayrollEngine.Request(d.number(), g.number(), Data.str(g.data(), "country"), Data.str(g.data(), "currency"), Data.str(d.data(), "runType"),
                LocalDate.parse(Data.str(d.data(), "periodStart")), end, Data.str(d.data(), "retroFrom") == null ? null : LocalDate.parse(Data.str(d.data(), "retroFrom"))));
        if (lines == null || lines.isEmpty()) throw new PlatformException.Invalid("The payroll engine returned no results.");
        List<Object> results = new ArrayList<>();
        for (PayrollEngine.ResultLine l : lines) {
            if (l.amount() <= 0) throw new PlatformException.Invalid("Result amounts must be positive minor units (" + l.component() + ").");
            results.add(Data.mapOf("employee", l.employee(), "costCentre", l.costCentre() == null ? "" : l.costCentre(), "component", l.component(), "amount", l.amount()));
        }
        return d.put("results", results).put("resultCount", (long) results.size()).put("calculatedBy", by.username()).put("calculatedOn", core.today().toString());
    }

    /** One PAYROLL_POSTING request: amounts summed per component, narration and item memos naming the run; FI resolves the accounts. */
    public PostingRequest toPostingRequest(Doc run, String company, String currency, List<Map<String, Object>> results, String actor) {
        Map<String, Long> byComponent = new LinkedHashMap<>();
        for (Map<String, Object> r : results) byComponent.merge(Data.str(r, "component"), Data.lng(r, "amount"), Long::sum);
        List<PostingRequest.Item> items = new ArrayList<>();
        byComponent.forEach((c, v) -> items.add(new PostingRequest.Item(c, v, Map.of(), "Payroll run " + run.number())));
        return new PostingRequest(BusinessEvents.PAYROLL_POSTING, company, LocalDate.parse(Data.str(run.data(), "periodEnd")), currency, "hcm", "HCM_PAYRUN", run.number(), null, "Payroll run " + run.number(), run.number(), Map.of(), items, List.of(), actor);
    }

    @SuppressWarnings("unchecked")
    private Doc post(Doc d, Principal by) {
        Doc g = group(d);
        List<Map<String, Object>> results = new ArrayList<>();
        if (d.data().get("results") instanceof List<?> l) for (Object o : l) results.add((Map<String, Object>) o);
        if (results.isEmpty()) throw new PlatformException.Invalid("The run has no results to post.");
        PostingResult r = posting.post(toPostingRequest(d, Data.str(g.data(), "companyCode"), Data.str(g.data(), "currency"), results, by.username()));
        core.audit(by.username(), "PAYRUN_POSTED", PAYRUN, d.number(), "FI document " + r.documentNumber());
        return d.put("fiDocument", r.documentNumber()).put("postedOn", core.today().toString());
    }
}
