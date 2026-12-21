package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Copilot tool (CO-066): the cost centres whose actual differs most from an approved plan, with the share of the plan used and its level, stated as facts. It does not guess a cause. Read only; the permission and
 * the company scope are those of the availability report.
 */
@Component
public class CoVarianceAiTool implements AiTool {
    private final CoAvailabilityService availability;

    public CoVarianceAiTool(CoAvailabilityService availability) { this.availability = availability; }

    @Override public String name() { return "co.explain_variance"; }
    @Override public String description() { return "List the cost centres with the largest difference between an approved plan and the actual of a year up to a month, with the share of the plan used and the level (OK, WARN, OVER). Gives the facts; it does not guess the cause."; }
    @Override public String requiredPermission() { return CoW1.P_AVAILABILITY_READ; }
    @Override public List<Param> parameters() {
        return List.of(new Param("companyCode", "string", "Company code", true), new Param("year", "number", "Year", true), new Param("plan", "string", "Approved plan number to compare with", true),
                new Param("asOfMonth", "number", "Up to month 1 to 12 (default 12)", false), new Param("top", "number", "How many cost centres (default 5, at most 20)", false));
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object execute(Map<String, Object> args, Principal caller) {
        String company = args.get("companyCode") instanceof String c && !c.isBlank() ? c.trim() : null;
        if (company == null) throw new PlatformException.Invalid("Give the company code.");
        if (!caller.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
        if (!(args.get("year") instanceof Number y) || !(args.get("plan") instanceof String plan) || plan.isBlank()) throw new PlatformException.Invalid("Give the year and the approved plan number.");
        int month = args.get("asOfMonth") instanceof Number m ? m.intValue() : 12, top = Math.max(1, Math.min(20, args.get("top") instanceof Number t ? t.intValue() : 5));
        Map<String, Object> r = availability.costCentres(company, y.intValue(), plan.trim(), month, null);
        List<Map<String, Object>> rows = new ArrayList<>((List<Map<String, Object>>) r.get("rows"));
        rows.sort(Comparator.comparingLong((Map<String, Object> x) -> Math.abs(Data.lng(x, "actual") - Data.lng(x, "plan"))).reversed());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> x : rows.subList(0, Math.min(top, rows.size()))) {
            long diff = Data.lng(x, "actual") - Data.lng(x, "plan");
            out.add(Data.mapOf("costCentre", x.get("costCentre"), "plan", x.get("plan"), "actual", x.get("actual"), "difference", diff, "usedBp", x.get("usedBp"), "level", x.get("level"),
                    "statement", "Cost centre " + x.get("costCentre") + ": actual " + x.get("actual") + " against a plan of " + x.get("plan") + " for the year (" + (diff >= 0 ? diff + " above" : -diff + " below") + " the full-year plan, minor units), level " + x.get("level") + "."));
        }
        return Data.mapOf("companyCode", company, "year", y.longValue(), "plan", plan.trim(), "asOfMonth", (long) month, "costCentres", out, "note", "The actual is to the month given; the plan is the whole year. The cause is not known to the system.");
    }
}
