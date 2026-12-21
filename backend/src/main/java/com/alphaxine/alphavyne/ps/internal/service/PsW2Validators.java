package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW2;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Checks of the gap wave 2 Project System reference kinds and of the activity types of a network. */
public final class PsW2Validators {
    private PsW2Validators() {}

    static LocalDate date(Map<String, Object> m, String f) { String s = Data.str(m, f); if (s == null) return null; try { return LocalDate.parse(s); } catch (DateTimeParseException e) { return null; } }

    /** Monday to Friday between two dates inclusive (no holiday calendar: the assignment is a plan, not a timesheet). */
    public static long workingDays(LocalDate from, LocalDate to) {
        long n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) n++;
        return n;
    }

    /** The WBS element codes of a project (every element, leaf or not). */
    static java.util.Set<String> wbsOf(Doc project) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (Map<String, Object> l : Data.lines(project.data())) if (Data.str(l, "wbs") != null) out.add(Data.str(l, "wbs"));
        return out;
    }

    /** PS-006: with ps.network.activity_type_required on, an activity with a planned cost or hours names its activity type. */
    public static void activityTypes(Doc d) {
        List<String> e = new ArrayList<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            boolean cost = Data.lng(l, "cost") > 0 || Data.lng(l, "plannedHours") > 0;
            if (cost && Data.str(l, "activityType") == null) e.add("Activity " + (Data.str(l, "id") == null ? "line " + i : Data.str(l, "id")) + " has a planned cost or hours; give its activity type.");
        }
        if (!e.isEmpty()) throw new PlatformException.Invalid(e);
    }

    /** PS-049: an assignment names a real project and element, an active employee, a period and hours; with ps.assignment.enforce_capacity on it cannot over-allocate the employee. */
    @Component
    public static class AssignmentValidator implements RefValidator {
        private final RecordStores stores;
        private final EmployeeDirectory employees;
        private final ConfigApi config;

        public AssignmentValidator(RecordStores stores, EmployeeDirectory employees, ConfigApi config) { this.stores = stores; this.employees = employees; this.config = config; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW2.ASSIGNMENT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d, "project")).orElse(null);
            if (prj == null) e.add("Project " + Data.str(d, "project") + " does not exist.");
            else if (Data.str(d, "wbs") != null && !wbsOf(prj).contains(Data.str(d, "wbs"))) e.add("WBS element " + Data.str(d, "wbs") + " is not in project " + prj.number() + ".");
            EmployeeDirectory.Employee emp = employees.find(Data.str(d, "employee")).orElse(null);
            if (emp == null) e.add("Employee " + Data.str(d, "employee") + " does not exist."); else if (!emp.active()) e.add("Employee " + emp.number() + " is not active.");
            LocalDate from = date(d, "fromDate"), to = date(d, "toDate");
            if (from == null || to == null) e.add("Give the dates as YYYY-MM-DD."); else if (to.isBefore(from)) e.add("The assignment ends before it starts.");
            long h = Data.lng(d, "hoursMilliPerDay");
            if (h <= 0 || h > 24_000) e.add("Hours per working day must be between 0.001 and 24.");
            long cap = config.number(PsW2.CFG_DAY_HOURS_MILLI, null);
            if (e.isEmpty() && cx.active() && cap > 0 && config.bool(PsW2.CFG_ASSIGN_ENFORCE, prj == null ? null : prj.companyCode())) {
                for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
                    if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
                    long sum = h;
                    for (Doc o : stores.of("ps").list(RecordStore.Query.of("ref." + PsW2.ASSIGNMENT).status("ACTIVE").data("employee", Data.str(d, "employee")).limit(10000))) {
                        if (o.number().equals(cx.code())) continue;
                        LocalDate of = date(o.data(), "fromDate"), ot = date(o.data(), "toDate");
                        if (of != null && ot != null && !day.isBefore(of) && !day.isAfter(ot)) sum += Data.lng(o.data(), "hoursMilliPerDay");
                    }
                    if (sum > cap) { e.add("Employee " + Data.str(d, "employee") + " would be assigned " + sum / 1000.0 + " hours on " + day + ", more than " + cap / 1000.0 + " (" + PsW2.CFG_ASSIGN_ENFORCE + " is on)."); break; }
                }
            }
            return e;
        }
    }

    @Component
    public static class SlaValidator implements RefValidator {
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW2.SLA; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            if (Data.lng(d, "responseMinutes") < 0 || Data.lng(d, "resolutionMinutes") < 0) e.add("Targets cannot be negative.");
            if (Data.lng(d, "responseMinutes") > 0 && Data.lng(d, "resolutionMinutes") > 0 && Data.lng(d, "resolutionMinutes") < Data.lng(d, "responseMinutes")) e.add("The resolution target cannot be shorter than the response target.");
            if (Data.lng(d, "availabilityBp") < 0 || Data.lng(d, "availabilityBp") > 10_000) e.add("Availability is between 0 and 10000 basis points.");
            if (Data.lng(d, "creditBp") < 0 || Data.lng(d, "creditBp") > 10_000) e.add("The credit is between 0 and 10000 basis points.");
            return e;
        }
    }

    @Component
    public static class WbsDocumentValidator implements RefValidator {
        private final RecordStores stores;
        private final ConfigApi config;

        public WbsDocumentValidator(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW2.WBS_DOCUMENT; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d, "project")).orElse(null);
            if (prj == null) { e.add("Project " + Data.str(d, "project") + " does not exist."); return e; }
            if (Data.str(d, "wbs") != null && !wbsOf(prj).contains(Data.str(d, "wbs"))) e.add("WBS element " + Data.str(d, "wbs") + " is not in project " + prj.number() + ".");
            boolean released = "RELEASED".equals(Data.str(d, "docStatus"));
            for (Doc o : stores.of("ps").list(RecordStore.Query.of("ref." + PsW2.WBS_DOCUMENT).data("project", prj.number()).limit(20000))) {
                if (o.number().equals(cx.code())) continue;
                boolean same = Data.str(d, "title").equalsIgnoreCase(String.valueOf(Data.str(o.data(), "title"))) && String.valueOf(Data.str(d, "wbs")).equals(String.valueOf(Data.str(o.data(), "wbs")));
                if (!same) continue;
                if (Data.str(d, "version").equalsIgnoreCase(String.valueOf(Data.str(o.data(), "version")))) e.add("Version " + Data.str(d, "version") + " of this title is already " + o.number() + ".");
                else if (released && cx.active() && "ACTIVE".equals(o.status()) && "RELEASED".equals(Data.str(o.data(), "docStatus")) && config.bool(PsW2.CFG_DOC_SINGLE_RELEASED, prj.companyCode()))
                    e.add("Version " + Data.str(o.data(), "version") + " (" + o.number() + ") is still released; mark it OBSOLETE first (" + PsW2.CFG_DOC_SINGLE_RELEASED + " is on).");
            }
            return e;
        }
    }

    @Component
    public static class InterestRateValidator implements RefValidator {
        private final RecordStores stores;

        public InterestRateValidator(RecordStores stores) { this.stores = stores; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW2.INTEREST_RATE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            if (Data.lng(d, "annualBp") < 0 || Data.lng(d, "annualBp") > 100_000) e.add("The rate is between 0 and 100000 basis points a year.");
            LocalDate from = date(d, "validFrom"), to = date(d, "validTo");
            if (from == null) e.add("Give the start date as YYYY-MM-DD."); else if (Data.str(d, "validTo") != null && (to == null || to.isBefore(from))) e.add("The end date is before the start date.");
            if (Data.str(d, "project") != null && stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d, "project")).isEmpty()) e.add("Project " + Data.str(d, "project") + " does not exist.");
            if (e.isEmpty() && cx.active()) for (Doc o : stores.of("ps").list(RecordStore.Query.of("ref." + PsW2.INTEREST_RATE).status("ACTIVE").limit(10000))) {
                if (o.number().equals(cx.code()) || !String.valueOf(Data.str(d, "companyCode")).equals(String.valueOf(Data.str(o.data(), "companyCode"))) || !String.valueOf(Data.str(d, "project")).equals(String.valueOf(Data.str(o.data(), "project")))) continue;
                LocalDate of = date(o.data(), "validFrom"), ot = date(o.data(), "validTo");
                if ((to == null || !of.isAfter(to)) && (ot == null || !from.isAfter(ot))) e.add("Rate " + o.number() + " covers the same company and project over the same dates.");
            }
            return e;
        }
    }

    @Component
    public static class OrderLinkValidator implements RefValidator {
        private final RecordStores stores;

        public OrderLinkValidator(RecordStores stores) { this.stores = stores; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW2.ORDER_LINK; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d, "project")).orElse(null);
            if (prj == null) { e.add("Project " + Data.str(d, "project") + " does not exist."); return e; }
            if (Data.str(d, "wbs") != null && !wbsOf(prj).contains(Data.str(d, "wbs"))) e.add("WBS element " + Data.str(d, "wbs") + " is not in project " + prj.number() + ".");
            Doc so = stores.of("sd").find("ORDER", Data.str(d, "salesOrder")).orElse(null);
            if (so == null) e.add("Sales order " + Data.str(d, "salesOrder") + " does not exist.");
            else {
                if (!so.companyCode().equals(prj.companyCode())) e.add("The sales order belongs to company code " + so.companyCode() + ", the project to " + prj.companyCode() + ".");
                if ("CANCELLED".equals(so.status())) e.add("Sales order " + so.number() + " is cancelled.");
            }
            if (cx.active()) for (Doc o : stores.of("ps").list(RecordStore.Query.of("ref." + PsW2.ORDER_LINK).status("ACTIVE").data("salesOrder", Data.str(d, "salesOrder")).limit(2000)))
                if (!o.number().equals(cx.code()) && Data.str(d, "project").equals(Data.str(o.data(), "project")) && String.valueOf(Data.str(d, "wbs")).equals(String.valueOf(Data.str(o.data(), "wbs")))) e.add("The order is already linked to this project and element by " + o.number() + ".");
            return e;
        }
    }

    @Component
    public static class MaterialReqValidator implements RefValidator {
        private final RecordStores stores;

        public MaterialReqValidator(RecordStores stores) { this.stores = stores; }

        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW2.MATERIAL_REQ; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            Map<String, Object> d = cx.data();
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d, "project")).orElse(null);
            if (prj == null) { e.add("Project " + Data.str(d, "project") + " does not exist."); return e; }
            if (Data.str(d, "wbs") != null && !wbsOf(prj).contains(Data.str(d, "wbs"))) e.add("WBS element " + Data.str(d, "wbs") + " is not in project " + prj.number() + ".");
            if (Data.lng(d, "qtyMilli") <= 0) e.add("The quantity must be greater than zero.");
            return e;
        }
    }
}
