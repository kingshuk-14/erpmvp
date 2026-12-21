package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.co.api.CoSettlementApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Component;

/** Checks of the gap wave W3 Project System reference kinds. */
public final class PsW3Validators {
    private PsW3Validators() {}

    private static LocalDate date(String s) { try { return s == null ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { return null; } }

    @Component
    public static class SettlementProfileValidator implements RefValidator {
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW3.SETTLEMENT_PROFILE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            for (String t : Data.str(cx.data(), "receiverTypes").split(",")) if (!t.isBlank() && !Arrays.asList(PsW3.RECEIVER_TYPES).contains(t.trim())) e.add("Receiver type " + t.trim() + " is not one of " + String.join(", ", PsW3.RECEIVER_TYPES) + ".");
            String from = Data.str(cx.data(), "elementFrom"), to = Data.str(cx.data(), "elementTo");
            if (from != null && to != null && from.compareTo(to) > 0) e.add("The first cost element is after the last.");
            return e;
        }
    }

    @Component
    public static class SettlementRuleValidator implements RefValidator {
        private final RecordStores stores;
        private final CoSettlementApi receivers;
        public SettlementRuleValidator(RecordStores stores, CoSettlementApi receivers) { this.stores = stores; this.receivers = receivers; }
        @Override public String module() { return "ps"; }
        @Override public String kind() { return PsW3.SETTLEMENT_RULE; }

        @Override
        public List<String> validate(Ctx cx) {
            List<String> e = new ArrayList<>();
            String project = Data.str(cx.data(), "project"), wbs = Data.str(cx.data(), "wbs"), type = Data.str(cx.data(), "receiverType"), rcv = Data.str(cx.data(), "receiver");
            long bp = Data.lng(cx.data(), "shareBp");
            if (bp < 1 || bp > 10_000) e.add("The share must be between 1 and 10000 basis points.");
            LocalDate vf = date(Data.str(cx.data(), "validFrom")), vt = date(Data.str(cx.data(), "validTo"));
            if (Data.str(cx.data(), "validFrom") != null && vf == null || Data.str(cx.data(), "validTo") != null && vt == null) e.add("Valid from and to are dates (YYYY-MM-DD).");
            if (vf != null && vt != null && vt.isBefore(vf)) e.add("Valid to is before valid from.");
            Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, project).orElse(null);
            if (prj == null) { e.add("Project " + project + " does not exist."); return e; }
            if (wbs != null && Data.lines(prj.data()).stream().noneMatch(l -> wbs.equals(Data.str(l, "wbs")))) e.add("WBS element " + wbs + " is not in project " + project + ".");
            switch (type) {
                case "GL" -> { if (!rcv.matches("[A-Za-z0-9_.\\-]{1,20}")) e.add("A G/L receiver is the settlement category, 1 to 20 letters, digits, underscore, dot or hyphen (it selects the receiver account in account determination)."); }
                case "ASSET" -> { if (rcv.isBlank()) e.add("Name the asset or asset under construction."); }
                default -> e.addAll(receivers.check(type, rcv, prj.companyCode(), PsSettlementService.chars(Data.str(cx.data(), "characteristics")), Data.str(cx.data(), "valueField")));
            }
            if (!"SEGMENT".equals(type) && (Data.str(cx.data(), "characteristics") != null || Data.str(cx.data(), "valueField") != null)) e.add("Characteristics and value field belong to a SEGMENT receiver only.");
            String profile = Data.str(cx.data(), "profile");
            if (profile != null) stores.of("ps").find("ref." + PsW3.SETTLEMENT_PROFILE, profile).ifPresent(p -> {
                if (!Arrays.stream(Data.str(p.data(), "receiverTypes").split(",")).map(String::trim).toList().contains(type)) e.add("Settlement profile " + profile + " does not allow receiver type " + type + ".");
            });
            if (cx.active() && e.isEmpty()) {
                long sum = bp;
                for (Doc d : stores.of("ps").list(RecordStore.Query.of("ref." + PsW3.SETTLEMENT_RULE).status("ACTIVE").data("project", project).limit(5000))) {
                    if (d.number().equals(cx.code()) || !java.util.Objects.equals(wbs, Data.str(d.data(), "wbs")) || !java.util.Objects.equals(profile, Data.str(d.data(), "profile"))) continue;
                    LocalDate of = date(Data.str(d.data(), "validFrom")), ot = date(Data.str(d.data(), "validTo"));
                    boolean overlap = (vt == null || of == null || !of.isAfter(vt)) && (ot == null || vf == null || !ot.isBefore(vf));
                    if (overlap) sum += Data.lng(d.data(), "shareBp");
                }
                if (sum > 10_000) e.add("The active rules of this scope would total " + sum + " basis points; the most is 10000.");
            }
            return e;
        }
    }
}
