package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contract lifecycle (SRC-009): clause library and templates, negotiation by redlines, click-to-sign records bound to a content digest, activation guards, renewal and
 * expiry with alerts, and obligation / milestone tracking. The click-to-sign record is NOT a qualified or legally recognised e-signature (approvals A-27).
 */
@Service("srcContractService")   // explicit: sd.internal.service.ContractService has the same simple name
public class ContractService {
    private final SrcCore core;

    public ContractService(SrcCore core) { this.core = core; }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> listOf(Doc d, String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (d.data().get(key) instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
        return out;
    }

    /** SHA-256 over what the parties agree to: vendor, term, currency, price lines and the clauses with their wording. */
    static String digest(Doc c) {
        StringBuilder sb = new StringBuilder();
        sb.append(Data.str(c.data(), "vendor")).append('|').append(Data.str(c.data(), "validFrom")).append('|').append(Data.str(c.data(), "validTo")).append('|').append(Data.str(c.data(), "currency")).append('|').append(Data.str(c.data(), "paymentTerms"));
        for (Map<String, Object> l : Data.lines(c.data())) sb.append("|L").append(Data.str(l, "material")).append(':').append(Data.str(l, "price")).append(':').append(Data.str(l, "maxQty"));
        for (Map<String, Object> cl : listOf(c, "clauses")) sb.append("|C").append(Data.str(cl, "code")).append(':').append(Data.str(cl, "text"));
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // ---- save ---------------------------------------------------------------------------------------------------------------------------------

    public Doc save(Doc d) {
        List<String> errors = new ArrayList<>();
        if (Data.bool(d.data(), "autoRenew") && Data.lng(d.data(), "renewalMonths") < 1) errors.add("An auto-renewing contract needs a renewal term in months.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        List<Map<String, Object>> sigs = listOf(d, "signatures");
        if (!sigs.isEmpty() && !digest(d).equals(Data.str(d.data(), "signedDigest"))) return d.put("signatures", new ArrayList<>()).put("signedDigest", "");   // changed after signing: signatures fall away
        return d;
    }

    // ---- actions ---------------------------------------------------------------------------------------------------------------------------------

    @Transactional
    public Doc act(Doc c, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "apply_template" -> {
                Doc t = core.ref(SrcDocTypes.R_CTEMPLATE, Data.str(params, "template")).orElseThrow(() -> new PlatformException.Invalid("Template " + Data.str(params, "template") + " is not active."));
                List<Map<String, Object>> clauses = new ArrayList<>();
                List<String> mandatory = new ArrayList<>();
                List<String> errors = new ArrayList<>();
                for (String code : SrcCore.csv(Data.str(t.data(), "clauses"))) {
                    Doc cl = core.ref(SrcDocTypes.R_CLAUSE, code).orElse(null);
                    if (cl == null) { errors.add("Clause " + code + " of the template is not an active clause."); continue; }
                    clauses.add(Data.mapOf("code", code, "title", Data.str(cl.data(), "name"), "text", Data.str(cl.data(), "text"), "version", 1L, "source", "LIBRARY"));
                    if (Data.bool(cl.data(), "mandatory")) mandatory.add(code);
                }
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                Doc out = c.put("template", t.number()).put("clauses", clauses).put("mandatoryClauses", mandatory).put("signatures", new ArrayList<>()).put("signedDigest", "");
                if (Data.str(out.data(), "paymentTerms") == null && Data.str(t.data(), "paymentTerms") != null) out = out.put("paymentTerms", Data.str(t.data(), "paymentTerms"));
                if (!Data.bool(out.data(), "autoRenew") && Data.bool(t.data(), "autoRenew")) out = out.put("autoRenew", true);
                if (out.data().get("renewalMonths") == null && t.data().get("renewalMonths") != null) out = out.put("renewalMonths", Data.lng(t.data(), "renewalMonths"));
                if (out.data().get("noticeDays") == null && t.data().get("noticeDays") != null) out = out.put("noticeDays", Data.lng(t.data(), "noticeDays"));
                return out;
            }
            case "add_clause" -> {
                String code = Data.str(params, "clause");
                Doc cl = core.ref(SrcDocTypes.R_CLAUSE, code).orElseThrow(() -> new PlatformException.Invalid("Clause " + code + " is not an active clause."));
                List<Map<String, Object>> clauses = listOf(c, "clauses");
                if (clauses.stream().anyMatch(x -> code.equals(Data.str(x, "code")))) throw new PlatformException.Invalid("Clause " + code + " is already in the contract.");
                clauses.add(Data.mapOf("code", code, "title", Data.str(cl.data(), "name"), "text", Data.str(cl.data(), "text"), "version", 1L, "source", "LIBRARY"));
                return c.put("clauses", clauses);
            }
            case "redline" -> {
                String code = Data.str(params, "clause");
                if (listOf(c, "clauses").stream().noneMatch(x -> code.equals(Data.str(x, "code")))) throw new PlatformException.Invalid("The contract has no clause " + code + ".");
                List<Map<String, Object>> reds = listOf(c, "redlines");
                reds.add(Data.mapOf("no", (long) reds.size() + 1, "clause", code, "text", Data.str(params, "text"), "side", Data.str(params, "side"), "comment", Data.str(params, "comment") == null ? "" : Data.str(params, "comment"),
                        "by", by.username(), "at", core.now().toString(), "status", "OPEN"));
                return c.put("redlines", reds);
            }
            case "resolve_redline" -> {
                long no = Data.lng(params, "redline");
                List<Map<String, Object>> reds = listOf(c, "redlines");
                Map<String, Object> r = reds.stream().filter(x -> Data.lng(x, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no redline " + no + "."));
                if (!"OPEN".equals(Data.str(r, "status"))) throw new PlatformException.Conflict("Redline " + no + " is already " + Data.str(r, "status") + ".");
                boolean accept = "ACCEPT".equals(Data.str(params, "decision"));
                r.put("status", accept ? "ACCEPTED" : "REJECTED"); r.put("decidedBy", by.username()); r.put("decidedAt", core.now().toString());
                Doc out = c.put("redlines", reds);
                if (accept) {
                    List<Map<String, Object>> clauses = listOf(c, "clauses");
                    for (Map<String, Object> cl : clauses) if (Data.str(r, "clause").equals(Data.str(cl, "code"))) { cl.put("text", Data.str(r, "text")); cl.put("version", Data.lng(cl, "version") + 1); cl.put("source", "NEGOTIATED"); }
                    out = out.put("clauses", clauses).put("signatures", new ArrayList<>()).put("signedDigest", "");   // the wording changed: earlier signatures no longer apply
                }
                return out;
            }
            case "schedule" -> {
                if (!"SCHEDULING_AGREEMENT".equals(Data.str(c.data(), "kind"))) throw new PlatformException.Invalid("Only a scheduling agreement has a delivery schedule; set its type to SCHEDULING_AGREEMENT.");
                String material = Data.str(params, "material");
                Map<String, Object> line = Data.lines(c.data()).stream().filter(l -> material.equals(Data.str(l, "material"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Material " + material + " is not on the agreement."));
                java.time.LocalDate date = SrcCore.date(Data.str(params, "deliveryDate"));
                if (date.isBefore(SrcCore.date(Data.str(c.data(), "validFrom"))) || date.isAfter(SrcCore.date(Data.str(c.data(), "validTo")))) throw new PlatformException.Invalid("The delivery date lies outside the validity of the agreement.");
                long qty = com.alphaxine.alphavyne.platform.common.records.Qty.milli(params, "qty");
                if (qty <= 0) throw new PlatformException.Invalid("The quantity must be positive.");
                List<Map<String, Object>> sched = listOf(c, "schedule");
                if (line.get("maxQty") != null) {
                    long max = Data.dec(line, "maxQty").movePointRight(3).longValue(), used = 0;
                    for (Map<String, Object> s : sched) if (material.equals(Data.str(s, "material")) && !"CANCELLED".equals(Data.str(s, "status"))) used += Data.lng(s, "qtyMilli");
                    if (used + qty > max) throw new PlatformException.Invalid("The schedule would exceed the maximum quantity of the agreement for " + material + ".");
                }
                sched.add(Data.mapOf("lineNo", (long) sched.size() + 1, "material", material, "uom", Data.str(line, "uom"), "date", date.toString(), "qtyMilli", qty, "status", "OPEN", "po", null, "addedBy", by.username()));
                return c.put("schedule", sched);
            }
            case "cancel_schedule" -> {
                long no = Data.lng(params, "lineNo");
                List<Map<String, Object>> sched = listOf(c, "schedule");
                Map<String, Object> l = sched.stream().filter(x -> Data.lng(x, "lineNo") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no schedule line " + no + "."));
                if (!"OPEN".equals(Data.str(l, "status"))) throw new PlatformException.Conflict("Schedule line " + no + " is " + Data.str(l, "status") + " and cannot be cancelled.");
                l.put("status", "CANCELLED");
                return c.put("schedule", sched);
            }
            case "sign" -> {
                String party = Data.str(params, "party");
                if (listOf(c, "redlines").stream().anyMatch(r -> "OPEN".equals(Data.str(r, "status")))) throw new PlatformException.Invalid("Resolve the open redlines before signing.");
                if (listOf(c, "clauses").isEmpty()) throw new PlatformException.Invalid("The contract has no clauses; apply a template first.");
                if ("BUYER".equals(party) && by.username().equals(c.createdBy())) throw new PlatformException.Invalid("The buyer's signature cannot come from the person who drafted the contract.");
                List<Map<String, Object>> sigs = listOf(c, "signatures");
                if (sigs.stream().anyMatch(x -> party.equals(Data.str(x, "party")))) throw new PlatformException.Conflict("The " + party.toLowerCase(java.util.Locale.ROOT) + " has already signed.");
                String dg = digest(c);
                if (!sigs.isEmpty() && !dg.equals(Data.str(c.data(), "signedDigest"))) sigs.clear();
                sigs.add(Data.mapOf("party", party, "name", Data.str(params, "signerName"), "by", by.username(), "at", core.now().toString(), "digest", dg));
                return c.put("signatures", sigs).put("signedDigest", dg);
            }
            case "activate" -> {
                List<String> errors = new ArrayList<>();
                if (listOf(c, "redlines").stream().anyMatch(r -> "OPEN".equals(Data.str(r, "status")))) errors.add("Resolve the open redlines first.");
                @SuppressWarnings("unchecked") List<Object> mand = c.data().get("mandatoryClauses") instanceof List<?> l ? (List<Object>) l : List.of();
                for (Object m : mand) if (listOf(c, "clauses").stream().noneMatch(x -> String.valueOf(m).equals(Data.str(x, "code")))) errors.add("The mandatory clause " + m + " is missing.");
                if (core.config().bool(SrcConfigKeys.REQUIRE_SIGNATURES, "*")) {
                    List<Map<String, Object>> sigs = listOf(c, "signatures");
                    String dg = digest(c);
                    for (String party : new String[] {"BUYER", "SUPPLIER"}) {
                        if (sigs.stream().noneMatch(x -> party.equals(Data.str(x, "party")) && dg.equals(Data.str(x, "digest")))) errors.add("The " + party.toLowerCase(java.util.Locale.ROOT) + " has not signed the current wording.");
                    }
                }
                if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
                return c.put("activatedOn", core.today().toString());
            }
            case "renew" -> {
                LocalDate to = SrcCore.date(Data.str(params, "newValidTo")), cur = SrcCore.date(Data.str(c.data(), "validTo"));
                if (!to.isAfter(cur)) throw new PlatformException.Invalid("The new end date must be after the current one (" + cur + ").");
                if (to.isBefore(core.today())) throw new PlatformException.Invalid("The new end date is in the past.");
                List<Map<String, Object>> hist = listOf(c, "renewals");
                hist.add(Data.mapOf("at", core.now().toString(), "by", by.username(), "from", cur.toString(), "to", to.toString(), "reason", Data.str(params, "reason") == null ? "" : Data.str(params, "reason")));
                return c.put("validTo", to.toString()).put("renewals", hist);
            }
            case "expire" -> {
                LocalDate end = SrcCore.date(Data.str(c.data(), "validTo"));
                if (!end.isBefore(core.today())) throw new PlatformException.Invalid("The contract runs until " + end + "; cancel it to end it earlier.");
                return c;
            }
            default -> { return c; }
        }
    }

    // ---- obligations -----------------------------------------------------------------------------------------------------------------------------

    public Doc saveObligation(Doc d) {
        Doc c = core.store().find(SrcDocTypes.CONTRACT, Data.str(d.data(), "contract")).orElseThrow();
        if ("CANCELLED".equals(c.status())) throw new PlatformException.Invalid("Contract " + c.number() + " is cancelled.");
        SrcCore.date(Data.str(d.data(), "dueDate"));
        return d;
    }

    public Doc actObligation(Doc d, String action, Principal by) { return "complete".equals(action) ? d.put("completedBy", by.username()).put("completedOn", core.today().toString()) : d; }

    // ---- sweep and expiry list ---------------------------------------------------------------------------------------------------------------------

    public record Expiring(String contract, String vendor, String validTo, long daysLeft, boolean autoRenew) {}

    public List<Expiring> expiring(int days) {
        List<Expiring> out = new ArrayList<>();
        LocalDate today = core.today();
        for (Doc c : core.all(SrcDocTypes.CONTRACT, "ACTIVE")) {
            LocalDate end = SrcCore.date(Data.str(c.data(), "validTo"));
            long left = ChronoUnit.DAYS.between(today, end);
            if (left <= days) out.add(new Expiring(c.number(), Data.str(c.data(), "vendor"), end.toString(), left, Data.bool(c.data(), "autoRenew")));
        }
        out.sort(Comparator.comparingLong(Expiring::daysLeft));
        return out;
    }

    /** Expires or auto-renews ended contracts, alerts ahead of the end (once per threshold) and marks overdue obligations. */
    @Transactional
    public Map<String, Object> sweep(LocalDate today, String actor) {
        int expired = 0, renewed = 0, alerts = 0, overdue = 0;
        List<Long> thresholds = new ArrayList<>();
        for (String t : SrcCore.csv(core.config().string(SrcConfigKeys.EXPIRY_DAYS, "*"))) { try { thresholds.add(Long.parseLong(t)); } catch (NumberFormatException ignore) { /* a bad entry is skipped */ } }
        thresholds.sort(Comparator.naturalOrder());
        for (Doc c : core.all(SrcDocTypes.CONTRACT, "ACTIVE")) {
            LocalDate end = SrcCore.date(Data.str(c.data(), "validTo"));
            long left = ChronoUnit.DAYS.between(today, end);
            if (left < 0) {
                if (Data.bool(c.data(), "autoRenew") && Data.lng(c.data(), "renewalMonths") > 0) {
                    LocalDate to = end;
                    while (to.isBefore(today)) to = to.plusMonths(Data.lng(c.data(), "renewalMonths"));
                    List<Map<String, Object>> hist = listOf(c, "renewals");
                    hist.add(Data.mapOf("at", core.now().toString(), "by", actor, "from", end.toString(), "to", to.toString(), "reason", "automatic renewal"));
                    core.save(c.put("validTo", to.toString()).put("renewals", hist), actor);
                    renewed++;
                    if (core.alert("CONTRACT_EXPIRY", Data.str(c.data(), "vendor"), c.number(), "Contract " + c.number() + " was renewed automatically until " + to + ".", actor).isPresent()) alerts++;
                } else {
                    core.save(c.withStatus("EXPIRED"), actor);
                    expired++;
                    if (core.alert("CONTRACT_EXPIRY", Data.str(c.data(), "vendor"), c.number(), "Contract " + c.number() + " expired on " + end + ".", actor).isPresent()) alerts++;
                }
                continue;
            }
            for (Long t : thresholds) {
                if (left <= t) {
                    if (core.alert("CONTRACT_EXPIRY", Data.str(c.data(), "vendor"), c.number(), "Contract " + c.number() + " ends on " + end + " (within " + t + " days)" + (Data.bool(c.data(), "autoRenew") ? "; it renews automatically." : "; renew or re-source it."), actor).isPresent()) alerts++;
                    break;
                }
            }
        }
        for (Doc o : core.all(SrcDocTypes.OBLIGATION, "OPEN")) {
            if (SrcCore.date(Data.str(o.data(), "dueDate")).isBefore(today)) {
                core.save(o.withStatus("OVERDUE"), actor);
                overdue++;
                if (core.alert("OBLIGATION_OVERDUE", null, o.number(), "Obligation " + o.number() + " of contract " + Data.str(o.data(), "contract") + " was due on " + Data.str(o.data(), "dueDate") + ": " + SrcCore.cut(Data.str(o.data(), "description"), 120), actor).isPresent()) alerts++;
            }
        }
        return Data.mapOf("expired", expired, "renewed", renewed, "alertsRaised", alerts, "obligationsOverdue", overdue);
    }
}
