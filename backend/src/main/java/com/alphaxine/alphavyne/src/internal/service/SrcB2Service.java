package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Wave B2 rules of Sourcing: sealed bids and controlled opening (SRC-007), total cost of ownership (SRC-010), evaluation teams and conflict declarations (SRC-012), best and final
 * offers (SRC-014), attestations (SRC-053), event questions and answers (SRC-008), split awards (SRC-011), contract hierarchy, value cap and amendments (SRC-035, SRC-037),
 * registration requirements (SRC-018) and supplier corrective actions (SRC-025). Every switch is off by default; with all of them off the behaviour is that of wave B1.
 */
@Component
public class SrcB2Service {
    private final SrcCore core;

    public SrcB2Service(SrcCore core) { this.core = core; }

    private boolean on(String key, String company) { return core.config().bool(key, company == null ? "*" : company); }

    private Doc rfq(String number) { return core.store().find(SrcDocTypes.RFQ, number).orElseThrow(() -> new PlatformException.NotFound("Event " + number + " not found.")); }

    private static Doc with(Doc d, String status, Map<String, Object> data) {
        return new Doc(d.id(), d.kind(), d.number(), d.companyCode(), status, d.partnerId(), d.docDate(), d.currency(), d.amount(), data, d.createdBy(), d.createdAt(), d.updatedBy(), d.updatedAt(), d.version());
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> list(Doc d, String key) {
        Object v = d.data().get(key);
        List<Map<String, Object>> out = new ArrayList<>();
        if (v instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
        return out;
    }

    public boolean handles(String kind) { return SrcB2.KINDS.contains(kind); }

    // ---- attestations (SRC-053) ------------------------------------------------------------------------------------------------------------

    /** Whether the person (or the vendor) holds an active, unexpired attestation of the type that covers the event. */
    public boolean attested(String person, String vendor, String type, String rfq) {
        for (Doc a : core.all(SrcB2.ATTEST, "ACTIVE")) {
            if (!type.equals(Data.str(a.data(), "attestType"))) continue;
            if (person != null && !person.equals(Data.str(a.data(), "person"))) continue;
            if (vendor != null && !vendor.equals(Data.str(a.data(), "vendor"))) continue;
            String ev = Data.str(a.data(), "rfq");
            if (ev != null && !ev.equals(rfq)) continue;
            String to = Data.str(a.data(), "validTo");
            if (to != null && SrcCore.date(to).isBefore(core.today())) continue;
            return true;
        }
        return false;
    }

    private void needAttestation(Doc rfq, Principal by, String type, String what) {
        if (!on(SrcB2.CFG_ATTEST, rfq.companyCode())) return;
        if (!attested(by.username(), null, type, rfq.number())) throw new PlatformException.Invalid(what + " needs a valid " + type + " attestation of " + by.username() + " (create an attestation of that type first).");
    }

    // ---- sealed bids and opening (SRC-007) -------------------------------------------------------------------------------------------------

    public boolean sealedActive(Doc rfq) { return Data.bool(rfq.data(), "sealed") && on(SrcB2.CFG_SEALED, rfq.companyCode()); }

    private Set<String> openers(Doc rfq, String envelope) {
        Set<String> out = new LinkedHashSet<>();
        for (Map<String, Object> o : list(rfq, "openings")) if (envelope.equals(Data.str(o, "envelope"))) out.add(Data.str(o, "by"));
        return out;
    }

    private int quorum(Doc rfq) { return (int) Math.max(1, core.config().number(SrcB2.CFG_OPEN_QUORUM, rfq.companyCode() == null ? "*" : rfq.companyCode())); }

    /** True when the bids of the event may be looked at: not sealed, or opened by enough different people (and, with two envelopes, the technical envelope first). */
    public boolean opened(Doc rfq) {
        if (!sealedActive(rfq)) return true;
        if (!"CLOSED".equals(rfq.status()) && !"AWARDED".equals(rfq.status()) && !"COMPLETED".equals(rfq.status())) return false;
        return openers(rfq, "COMMERCIAL").size() >= quorum(rfq);
    }

    /** True when the technical envelope of a two-envelope sealed event has been opened by enough different people. */
    public boolean technicalOpened(Doc rfq) { return sealedActive(rfq) && Data.bool(rfq.data(), "twoEnvelope") && openers(rfq, "TECHNICAL").size() >= quorum(rfq); }

    /** Called by the comparison of a sealed event. */
    public void requireOpened(Doc rfq) {
        if (!opened(rfq)) throw new PlatformException.Conflict("The bids of event " + rfq.number() + " are sealed until " + quorum(rfq) + " different people have recorded the opening.");
    }

    public boolean visibleBid(Doc bid, Principal by) {
        String r = Data.str(bid.data(), "rfq");
        if (r == null) return true;
        Doc e = core.store().find(SrcDocTypes.RFQ, r).orElse(null);
        return e == null || opened(e) || by.username().equals(bid.createdBy())
                || (core.config().bool(com.alphaxine.alphavyne.src.api.SrcW3.CFG_TECH_MASK, null) && technicalOpened(e) && by.permissions().contains(com.alphaxine.alphavyne.src.api.SrcW1.P_TECH_VIEW));
    }

    private Doc openBids(Doc rfq, Map<String, Object> params, Principal by) {
        if (!sealedActive(rfq)) throw new PlatformException.Invalid("Event " + rfq.number() + " is not sealed (or sealed bids are switched off); there is nothing to open.");
        String env = Data.str(params, "envelope");
        if (!Data.bool(rfq.data(), "twoEnvelope") && "TECHNICAL".equals(env)) throw new PlatformException.Invalid("This event has one envelope; record the COMMERCIAL opening.");
        if (LocalDate.parse(Data.str(rfq.data(), "deadline")).isAfter(core.today())) throw new PlatformException.Invalid("The response deadline is " + Data.str(rfq.data(), "deadline") + "; bids cannot be opened before it.");
        needAttestation(rfq, by, "NDA", "Opening the bids");
        if (openers(rfq, env).contains(by.username())) throw new PlatformException.Invalid("You have already recorded the " + env.toLowerCase(java.util.Locale.ROOT) + " opening; another person must record the next one.");
        if ("COMMERCIAL".equals(env) && Data.bool(rfq.data(), "twoEnvelope")) {
            if (openers(rfq, "TECHNICAL").size() < quorum(rfq)) throw new PlatformException.Invalid("Open the technical envelope first (" + quorum(rfq) + " different people).");
            for (Doc b : core.byField(SrcDocTypes.BID, "rfq", rfq.number())) {
                if (!"SUBMITTED".equals(b.status())) continue;
                if (b.data().get("technicalScore") == null && teamScore(rfq, b.number()) == null)
                    throw new PlatformException.Invalid("Bid " + b.number() + " has no technical score yet; score every bid before the commercial envelope is opened.");
            }
        }
        List<Map<String, Object>> ops = list(rfq, "openings");
        ops.add(Data.mapOf("envelope", env, "by", by.username(), "at", core.now().toString()));
        core.audit(by.username(), "RFQ_BIDS_OPENED", SrcDocTypes.RFQ, rfq.number(), env + " opening recorded");
        return rfq.put("openings", ops);
    }

    // ---- total cost of ownership (SRC-010) -------------------------------------------------------------------------------------------------

    /** The bid total used by the comparison: with the switch on, plus freight, duty, other cost and the cost of the days to pay. */
    public long comparisonTotal(Doc rfq, Doc bid) {
        long total = Data.lng(bid.data(), "total");
        if (!on(SrcB2.CFG_TCO, rfq.companyCode())) return total;
        long extra = Data.lng(bid.data(), "freight") + Data.lng(bid.data(), "duty") + Data.lng(bid.data(), "otherCost");
        long bp = core.config().number(SrcB2.CFG_COST_OF_CAPITAL, rfq.companyCode() == null ? "*" : rfq.companyCode());
        long days = Data.lng(bid.data(), "paymentDays");
        long financing = bp <= 0 || days <= 0 ? 0 : BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(bp)).multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(3_650_000L), 0, RoundingMode.HALF_UP).longValueExact();
        return total + extra + financing;
    }

    // ---- bids and rounds (SRC-014) ---------------------------------------------------------------------------------------------------------

    public long round(Doc rfq) { return Math.max(1, Data.lng(rfq.data(), "round")); }

    /** Stamps the round on a bid and applies the supplier-side NDA gate when it is submitted. */
    public Doc stampBid(Doc bid, Doc rfq, boolean submitting) {
        if (submitting && on(SrcB2.CFG_ATTEST, rfq.companyCode()) && !attested(null, Data.str(bid.data(), "vendor"), "NDA", rfq.number()))
            throw new PlatformException.Invalid("The supplier has not accepted the non-disclosure terms of event " + rfq.number() + " (an NDA attestation for the vendor is needed before it bids).");
        return bid.data().get("round") != null ? bid : bid.put("round", round(rfq));
    }

    /** True when the bid belongs to an earlier round than the event is in (it no longer blocks a new bid of the same vendor). */
    public boolean superseded(Doc bid, Doc rfq) { return Data.lng(bid.data(), "round") > 0 && Data.lng(bid.data(), "round") < round(rfq); }

    // ---- evaluation team (SRC-012) ---------------------------------------------------------------------------------------------------------

    /** The weighted average score (0-100, rounded) the team gave the bid, or null when no usable submitted scoring exists or the switch is off. */
    public Long teamScore(Doc rfq, String bid) {
        if (!on(SrcB2.CFG_TEAM, rfq.companyCode())) return null;
        Map<String, Long> weights = new LinkedHashMap<>();
        for (Map<String, Object> e : list(rfq, "evaluators")) weights.put(Data.str(e, "user"), e.get("weightBp") == null ? 0L : Data.lng(e, "weightBp"));
        long sum = 0, w = 0;
        for (Doc ev : core.byField(SrcB2.EVAL, "rfq", rfq.number())) {
            if (!"SUBMITTED".equals(ev.status()) || !"NONE".equals(Data.str(ev.data(), "coi"))) continue;
            long weight = weights.getOrDefault(Data.str(ev.data(), "evaluator"), 0L);
            if (weight <= 0) weight = 1;
            for (Map<String, Object> l : Data.lines(ev.data())) if (bid.equals(Data.str(l, "bid"))) { sum += weight * Data.lng(l, "score"); w += weight; }
        }
        return w == 0 ? null : (sum + w / 2) / w;
    }

    private Doc addEvaluator(Doc rfq, Map<String, Object> params) {
        String user = Data.str(params, "user");
        List<Map<String, Object>> ev = list(rfq, "evaluators");
        for (Map<String, Object> e : ev) if (user.equals(Data.str(e, "user"))) throw new PlatformException.Invalid(user + " is already an evaluator of this event.");
        Map<String, Object> m = Data.mapOf("user", user);
        if (params.get("weightBp") != null) m.put("weightBp", Data.lng(params, "weightBp"));
        ev.add(m);
        return rfq.put("evaluators", ev);
    }

    private Doc saveEval(Doc d, Principal by, boolean creating) {
        Doc rfq = rfq(Data.str(d.data(), "rfq"));
        List<String> errors = new ArrayList<>();
        if (!on(SrcB2.CFG_TEAM, rfq.companyCode())) errors.add("Evaluation teams are switched off (src.b2.team_scoring).");
        String me = creating || Data.str(d.data(), "evaluator") == null ? by.username() : Data.str(d.data(), "evaluator");
        List<Map<String, Object>> team = list(rfq, "evaluators");
        if (!team.isEmpty() && team.stream().noneMatch(e -> me.equals(Data.str(e, "user")))) errors.add(me + " is not an evaluator of event " + rfq.number() + ".");
        if ("CONFLICT".equals(Data.str(d.data(), "coi")) && Data.str(d.data(), "coiNote") == null) errors.add("Describe the conflict of interest.");
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String b = Data.str(l, "bid");
            Doc bid = core.store().find(SrcDocTypes.BID, b).orElse(null);
            if (bid == null || !rfq.number().equals(Data.str(bid.data(), "rfq"))) errors.add("Bid " + b + " does not belong to event " + rfq.number() + ".");
            if (!seen.add(b)) errors.add("Bid " + b + " is scored twice.");
            long sc = Data.lng(l, "score");
            if (sc < 0 || sc > 100) errors.add("A score is between 0 and 100.");
        }
        if (creating) for (Doc o : core.byField(SrcB2.EVAL, "rfq", rfq.number())) if (me.equals(Data.str(o.data(), "evaluator")) && !"WITHDRAWN".equals(o.status())) errors.add("You already have scoring " + o.number() + " for this event.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("evaluator", me);
    }

    private Doc actEval(Doc d, String action, Principal by) {
        if (!"submit".equals(action)) return d;
        Doc rfq = rfq(Data.str(d.data(), "rfq"));
        if ("CONFLICT".equals(Data.str(d.data(), "coi"))) throw new PlatformException.Invalid("A declared conflict of interest excludes the evaluator: withdraw this scoring.");
        if (Data.lines(d.data()).isEmpty()) throw new PlatformException.Invalid("Score at least one bid.");
        if (!by.username().equals(Data.str(d.data(), "evaluator"))) throw new PlatformException.Invalid("Only the evaluator can submit the scores.");
        needAttestation(rfq, by, "COI", "Submitting scores");
        if ("PUBLISHED".equals(rfq.status()) && sealedActive(rfq)) throw new PlatformException.Conflict("The bids are sealed; scores can be submitted once they are opened.");
        return d;
    }

    // ---- questions and answers (SRC-008) ---------------------------------------------------------------------------------------------------

    private Doc saveQa(Doc d, Principal by, boolean creating) {
        Doc rfq = rfq(Data.str(d.data(), "rfq"));
        if ("DRAFT".equals(rfq.status()) || "CANCELLED".equals(rfq.status())) throw new PlatformException.Invalid("Event " + rfq.number() + " is " + rfq.status() + "; questions are taken while it is published.");
        return creating ? d.put("askedBy", by.username()).put("askedAt", core.now().toString()) : d;
    }

    private Doc actQa(Doc d, String action, Map<String, Object> params, Principal by) {
        if (!"answer".equals(action)) return d;
        return d.put("answer", Data.str(params, "answer")).put("broadcast", Data.bool(params, "broadcast")).put("answeredBy", by.username()).put("answeredAt", core.now().toString());
    }

    /** The answered questions an invited supplier may see: the ones sent to everybody, and the ones it asked itself. */
    public List<Map<String, Object>> questionsFor(String rfq, String vendor) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc q : core.byField(SrcB2.QA, "rfq", rfq)) {
            boolean mine = vendor.equals(Data.str(q.data(), "vendor"));
            boolean shared = "ANSWERED".equals(q.status()) && Data.bool(q.data(), "broadcast");
            if (!mine && !shared) continue;
            out.add(Data.mapOf("number", q.number(), "question", mine || shared ? Data.str(q.data(), "question") : null, "answer", "ANSWERED".equals(q.status()) ? Data.str(q.data(), "answer") : null, "mine", mine, "status", q.status()));
        }
        return out;
    }

    /** A supplier's question (asked through the portal): kept as an open question of the event. */
    public Doc askQuestion(String rfq, String vendor, String text, String actor) {
        Doc e = rfq(rfq);
        if (!"PUBLISHED".equals(e.status())) throw new PlatformException.Conflict("Event " + rfq + " is " + e.status() + "; questions are taken while it is published.");
        if (text == null || text.isBlank()) throw new PlatformException.Invalid("Write the question.");
        return core.insert(SrcB2.QA, "OPEN", null, vendor, null, 0, Data.mapOf("rfq", rfq, "vendor", vendor, "question", text, "askedBy", actor, "askedAt", core.now().toString()), actor);
    }

    // ---- request for another round (SRC-014) -----------------------------------------------------------------------------------------------

    private Doc bafo(Doc rfq, Map<String, Object> params, Principal by) {
        if (!on(SrcB2.CFG_BAFO, rfq.companyCode())) throw new PlatformException.Invalid("Best and final offers are switched off (src.b2.bafo).");
        if (!SourcingService.isRfq(rfq) && !"RFP".equals(Data.str(rfq.data(), "rfxType"))) throw new PlatformException.Invalid("An RFI has no prices to improve.");
        LocalDate nd = SrcCore.date(Data.str(params, "newDeadline"));
        if (!nd.isAfter(core.today())) throw new PlatformException.Invalid("The new deadline must lie after today.");
        List<Map<String, Object>> hist = list(rfq, "rounds");
        hist.add(Data.mapOf("round", round(rfq), "closedDeadline", Data.str(rfq.data(), "deadline"), "requestedBy", by.username(), "at", core.now().toString(), "note", Data.str(params, "note")));
        core.audit(by.username(), "RFQ_BAFO_REQUESTED", SrcDocTypes.RFQ, rfq.number(), "round " + (round(rfq) + 1) + " until " + nd);
        return rfq.put("rounds", hist).put("round", round(rfq) + 1).put("deadline", nd.toString()).put("openings", new ArrayList<>());
    }

    // ---- RFQ hooks -------------------------------------------------------------------------------------------------------------------------

    /** Checks of an event on save: a line without a material is a service or free-text line and needs a description. */
    public Doc beforeSaveRfq(Doc d) {
        List<String> errors = new ArrayList<>();
        int n = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            n++;
            boolean noMat = Data.str(l, "material") == null;
            if (noMat && Data.str(l, "description") == null) errors.add("Line " + n + " names no material: describe the service or item.");
            if (!noMat && "FREE_TEXT".equals(Data.str(l, "lineType"))) errors.add("Line " + n + " is a free-text line but names a material.");
        }
        if ((Data.bool(d.data(), "twoEnvelope")) && !Data.bool(d.data(), "sealed")) errors.add("Two envelopes need a sealed event.");
        errors.addAll(SrcW1Service.checkAlternates(Data.lines(d.data())));   // wave W1 (SRC-003)
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Actions of an event that belong to wave B2; null when the action is not one of them. */
    public Doc actRfq(Doc rfq, String action, Map<String, Object> params, Principal by) {
        return switch (action) {
            case "open_bids" -> openBids(rfq, params, by);
            case "request_bafo" -> bafo(rfq, params, by);
            case "add_evaluator" -> addEvaluator(rfq, params);
            default -> null;
        };
    }

    // ---- registration requirements (SRC-018) -----------------------------------------------------------------------------------------------

    /** The requirements that apply to a registration and whether each document type is verified. */
    public Map<String, Object> registrationRequirements(String registration, OnboardingService onboarding) {
        Doc reg = core.store().find(SrcDocTypes.SUPPLIER_REG, registration).orElseThrow(() -> new PlatformException.NotFound("Registration " + registration + " not found."));
        Map<String, String> status = new LinkedHashMap<>();
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) onboarding.checklist(registration).get("documents");
        for (Map<String, Object> r : rows) status.put(Data.str(r, "docType"), Data.str(r, "status"));
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> blockers = new ArrayList<>();
        for (Doc rq : core.refs(SrcB2.R_REG_REQ)) {
            String cat = Data.str(rq.data(), "category"), cty = Data.str(rq.data(), "country");
            if (cat != null && !cat.equals(Data.str(reg.data(), "category"))) continue;
            if (cty != null && !cty.equalsIgnoreCase(Data.str(reg.data(), "country"))) continue;
            List<Map<String, Object>> docs = new ArrayList<>();
            for (String t : SrcCore.csv(Data.str(rq.data(), "requiredDocTypes"))) {
                String st = status.getOrDefault(t, "MISSING");
                docs.add(Data.mapOf("docType", t, "status", st));
                if (!"VERIFIED".equals(st)) blockers.add(rq.number() + ": document type " + t + " is " + st.toLowerCase(java.util.Locale.ROOT) + ".");
            }
            out.add(Data.mapOf("requirement", rq.number(), "name", Data.str(rq.data(), "name"), "questionnaire", Data.str(rq.data(), "questionnaire"), "taxFormNote", Data.str(rq.data(), "taxFormNote"), "documents", docs));
        }
        return Data.mapOf("registration", registration, "requirements", out, "blockers", blockers, "enforced", on(SrcB2.CFG_REG_REQ, reg.companyCode()));
    }

    public void beforeApprove(Doc reg, OnboardingService onboarding) {
        if (!on(SrcB2.CFG_REG_REQ, reg.companyCode())) return;
        @SuppressWarnings("unchecked") List<String> blockers = (List<String>) registrationRequirements(reg.number(), onboarding).get("blockers");
        if (!blockers.isEmpty()) throw new PlatformException.Invalid(blockers);
    }

    // ---- contracts (SRC-035, SRC-037) ------------------------------------------------------------------------------------------------------

    public Doc checkContract(Doc d) {
        String parent = Data.str(d.data(), "parentContract");
        List<String> errors = new ArrayList<>();
        if (parent != null) {
            Doc p = core.store().find(SrcDocTypes.CONTRACT, parent).orElse(null);
            if (p == null) errors.add("Master agreement " + parent + " does not exist.");
            else {
                if (p.number().equals(d.number())) errors.add("A contract cannot sit under itself.");
                if (!Data.str(p.data(), "vendor").equals(Data.str(d.data(), "vendor"))) errors.add("The master agreement belongs to another vendor.");
                if (!Data.str(p.data(), "currency").equals(Data.str(d.data(), "currency"))) errors.add("The master agreement is in another currency.");
                if (Data.str(p.data(), "parentContract") != null) errors.add("Only two levels are supported: the master agreement is itself a child of " + Data.str(p.data(), "parentContract") + ".");
                if (on(SrcB2.CFG_CONTRACT, d.companyCode())) {
                    if (SrcCore.date(Data.str(d.data(), "validTo")).isAfter(SrcCore.date(Data.str(p.data(), "validTo")))) errors.add("The contract runs beyond its master agreement (" + Data.str(p.data(), "validTo") + ").");
                    if (SrcCore.date(Data.str(d.data(), "validFrom")).isBefore(SrcCore.date(Data.str(p.data(), "validFrom")))) errors.add("The contract starts before its master agreement.");
                }
            }
        }
        if (d.data().get("valueCap") != null && Data.lng(d.data(), "valueCap") <= 0) errors.add("The value cap must be above zero (leave it empty for none).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc amend(Doc c, Map<String, Object> params, Principal by) {
        if (!on(SrcB2.CFG_CONTRACT, c.companyCode())) throw new PlatformException.Invalid("Contract amendments are switched off (src.b2.contract_controls).");
        String nv = Data.str(params, "newValidTo");
        if (nv == null && params.get("newValueCap") == null) throw new PlatformException.Invalid("Give a new end date or a new value cap.");
        Map<String, Object> data = new LinkedHashMap<>(c.data());
        List<Map<String, Object>> hist = list(c, "amendments");
        Map<String, Object> h = Data.mapOf("no", (long) hist.size() + 1, "at", core.now().toString(), "by", by.username(), "reason", Data.str(params, "reason"), "oldValidTo", Data.str(c.data(), "validTo"));
        if (nv != null) {
            if (SrcCore.date(nv).isBefore(core.today())) throw new PlatformException.Invalid("The new end date is in the past.");
            String parent = Data.str(c.data(), "parentContract");
            if (parent != null && SrcCore.date(nv).isAfter(SrcCore.date(Data.str(core.store().find(SrcDocTypes.CONTRACT, parent).orElseThrow().data(), "validTo")))) throw new PlatformException.Invalid("The new end date runs beyond the master agreement.");
            data.put("validTo", nv);
        }
        if (params.get("newValueCap") != null) {
            long cap = Data.lng(params, "newValueCap");
            if (cap <= 0) throw new PlatformException.Invalid("The value cap must be above zero.");
            h.put("oldValueCap", c.data().get("valueCap")); h.put("newValueCap", cap);
            data.put("valueCap", cap);
        }
        hist.add(h);
        data.put("amendments", hist);
        data.put("version", (long) hist.size() + 1);
        core.audit(by.username(), "CONTRACT_AMENDED", SrcDocTypes.CONTRACT, c.number(), "version " + (hist.size() + 1) + ": " + Data.str(params, "reason"));
        return c.withData(data);
    }

    /** Wave B2 contract actions; null when the action is not one of them. */
    public Doc actContract(Doc c, String action, Map<String, Object> params, Principal by) { return "amend".equals(action) ? amend(c, params, by) : null; }

    /** The value cap of a contract in minor units (0 = none or the switch is off). */
    public long valueCap(Doc contract) { return on(SrcB2.CFG_CONTRACT, contract.companyCode()) && contract.data().get("valueCap") != null ? Data.lng(contract.data(), "valueCap") : 0; }

    // ---- split award (SRC-011) -------------------------------------------------------------------------------------------------------------

    private Doc saveSplit(Doc d) {
        Doc rfq = rfq(Data.str(d.data(), "rfq"));
        List<String> errors = new ArrayList<>();
        if (!"CLOSED".equals(rfq.status())) errors.add("Event " + rfq.number() + " is " + rfq.status() + "; a split award needs a closed event.");
        if ("RFI".equals(Data.str(rfq.data(), "rfxType"))) errors.add("An RFI cannot be awarded.");
        Map<Long, Long> sums = new LinkedHashMap<>();
        Set<String> pairs = new LinkedHashSet<>();
        Set<Long> lineNos = new LinkedHashSet<>();
        for (Map<String, Object> l : Data.lines(rfq.data())) lineNos.add(Data.lng(l, "lineNo"));
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "rfqLine"), sh = Data.lng(l, "shareBp");
            String b = Data.str(l, "bid");
            if (!lineNos.contains(no)) errors.add("Event " + rfq.number() + " has no line " + no + ".");
            if (sh <= 0 || sh > 10_000) errors.add("A share is between 1 and 10000 basis points.");
            if (!pairs.add(no + "|" + b)) errors.add("Bid " + b + " is allocated twice on line " + no + ".");
            Doc bid = core.store().find(SrcDocTypes.BID, b).orElse(null);
            if (bid == null || !rfq.number().equals(Data.str(bid.data(), "rfq"))) { errors.add("Bid " + b + " does not belong to event " + rfq.number() + "."); continue; }
            if (!"SUBMITTED".equals(bid.status())) errors.add("Bid " + b + " is " + bid.status() + ".");
            boolean prices = Data.lines(bid.data()).stream().anyMatch(x -> Data.lng(x, "rfqLine") == no);
            if (!prices) errors.add("Bid " + b + " does not price line " + no + ".");
            sums.merge(no, sh, Long::sum);
        }
        for (Long no : lineNos) if (sums.getOrDefault(no, 0L) != 10_000) errors.add("Line " + no + " is allocated " + sums.getOrDefault(no, 0L) + " of 10000 basis points.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc executeSplit(Doc d, Principal by) {
        saveSplit(d);
        Doc rfq = core.store().findForUpdate(SrcDocTypes.RFQ, Data.str(d.data(), "rfq")).orElseThrow();
        if (!"CLOSED".equals(rfq.status())) throw new PlatformException.Conflict("Event " + rfq.number() + " is " + rfq.status() + ".");
        LocalDate validTo = SrcCore.date(Data.str(d.data(), "contractValidTo"));
        if (validTo.isBefore(core.today())) throw new PlatformException.Invalid("The contract end date is in the past.");
        Map<Long, Map<String, Object>> rlines = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(rfq.data())) rlines.put(Data.lng(l, "lineNo"), l);
        Map<String, List<Map<String, Object>>> byBid = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) byBid.computeIfAbsent(Data.str(l, "bid"), k -> new ArrayList<>()).add(l);
        List<String> contracts = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> e : byBid.entrySet()) {
            Doc bid = core.store().findForUpdate(SrcDocTypes.BID, e.getKey()).orElseThrow();
            Map<Long, Long> prices = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(bid.data())) prices.put(Data.lng(l, "rfqLine"), Data.lng(l, "unitPrice"));
            List<Map<String, Object>> clines = new ArrayList<>();
            int n = 0;
            for (Map<String, Object> a : e.getValue()) {
                n++;
                Map<String, Object> rl = rlines.get(Data.lng(a, "rfqLine"));
                BigDecimal max = Data.dec(rl, "qty").multiply(BigDecimal.valueOf(Data.lng(a, "shareBp"))).divide(BigDecimal.valueOf(10_000), 3, RoundingMode.HALF_UP);
                Map<String, Object> cl = Data.mapOf("lineNo", (long) n, "uom", Data.str(rl, "uom"), "price", prices.get(Data.lng(a, "rfqLine")), "maxQty", max);
                if (Data.str(rl, "material") != null) cl.put("material", Data.str(rl, "material"));
                if (Data.str(rl, "description") != null) cl.put("description", Data.str(rl, "description"));
                clines.add(cl);
            }
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("companyCode", rfq.companyCode()); c.put("vendor", Data.str(bid.data(), "vendor")); c.put("currency", Data.str(rfq.data(), "currency")); c.put("docDate", core.today().toString());
            c.put("validFrom", core.today().toString()); c.put("validTo", validTo.toString()); c.put("rfq", rfq.number()); c.put("note", "Split award " + d.number() + " from bid " + bid.number());
            c.put("leadTimeDays", Data.lng(bid.data(), "leadTimeDays")); c.put("lines", clines);
            if (Data.str(bid.data(), "paymentTerms") != null) c.put("paymentTerms", Data.str(bid.data(), "paymentTerms"));
            if (Data.str(rfq.data(), "category") != null) c.put("category", Data.str(rfq.data(), "category"));
            String number = core.next(SourcingService.CONTRACT_RANGE);
            core.store().insert(new Doc(0, SrcDocTypes.CONTRACT, number, rfq.companyCode(), "ACTIVE", Data.str(bid.data(), "vendor"), core.today(), Data.str(rfq.data(), "currency"), 0, c, by.username(), core.now(), by.username(), core.now(), 0));
            core.store().update(with(bid, "AWARDED", bid.data()));
            core.links().link(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("SRC_RFQ", rfq.number()), new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("SRC_CONTRACT", number),
                    com.alphaxine.alphavyne.platform.documents.api.DocumentLinks.Kind.FOLLOW_ON, rfq.companyCode(), by.username());
            contracts.add(number);
        }
        for (Doc o : core.byField(SrcDocTypes.BID, "rfq", rfq.number())) {
            if (byBid.containsKey(o.number()) || !"SUBMITTED".equals(o.status())) continue;
            Doc lock = core.store().findForUpdate(SrcDocTypes.BID, o.number()).orElseThrow();
            core.store().update(with(lock, "REJECTED", lock.data()));
        }
        Map<String, Object> rd = new LinkedHashMap<>(rfq.data());
        rd.put("contracts", contracts); rd.put("splitAward", d.number()); rd.put("awardedBid", byBid.keySet().iterator().next()); rd.put("contract", contracts.get(0));
        core.store().update(with(rfq, "AWARDED", rd));
        core.audit(by.username(), "RFQ_SPLIT_AWARDED", SrcDocTypes.RFQ, rfq.number(), "split award " + d.number() + ": " + String.join(", ", contracts));
        return d.put("contracts", contracts);
    }

    // ---- hook entry points -----------------------------------------------------------------------------------------------------------------

    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        switch (d.kind()) {
            case SrcB2.QA -> { return saveQa(d, by, creating); }
            case SrcB2.SPLIT -> { return saveSplit(d); }
            case SrcB2.EVAL -> { return saveEval(d, by, creating); }
            case SrcB2.ATTEST -> {
                String person = Data.str(d.data(), "person"), vendor = Data.str(d.data(), "vendor");
                if (person == null && vendor == null) person = by.username();
                if (person != null && vendor == null && !person.equals(by.username()) && !by.has("src.attest.update")) throw new PlatformException.Invalid("An attestation is given by the person themselves.");
                Doc r = person == null ? d : d.put("person", person);
                return r.put("acceptedAt", core.now().toString());
            }
            case SrcB2.CAR -> { return d; }
            default -> { return d; }
        }
    }

    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        switch (d.kind()) {
            case SrcB2.QA -> { return actQa(d, action, params, by); }
            case SrcB2.SPLIT -> { return "execute".equals(action) ? executeSplit(d, by) : d; }
            case SrcB2.EVAL -> { return actEval(d, action, by); }
            case SrcB2.CAR -> {
                if ("verify".equals(action) && by.username().equals(d.createdBy())) throw new PlatformException.Invalid("The person who raised the corrective action cannot verify it.");
                if ("plan".equals(action)) return d.put("rootCause", Data.str(params, "rootCause")).put("correctiveAction", Data.str(params, "correctiveAction")).put("dueDate", Data.str(params, "dueDate"));
                if ("verify".equals(action)) return d.put("verification", Data.str(params, "verification"));
                return d;
            }
            default -> { return d; }
        }
    }

    // ---- dashboard (SRC-043) ---------------------------------------------------------------------------------------------------------------

    public Map<String, Object> dashboard(LocalDate from, LocalDate to) {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long cycleDays = 0, cycleN = 0, invited = 0, responded = 0;
        Map<String, Long> awardsByBuyer = new LinkedHashMap<>();
        for (Doc r : core.all(SrcDocTypes.RFQ)) {
            LocalDate dd = r.docDate() != null ? r.docDate() : LocalDate.parse(Data.str(r.data(), "docDate"));
            if (dd.isBefore(from) || dd.isAfter(to)) continue;
            byStatus.merge(r.status(), 1L, Long::sum);
            if ("DRAFT".equals(r.status()) || "CANCELLED".equals(r.status())) continue;
            Set<String> inv = new LinkedHashSet<>(stringList(r, "invitees"));
            Set<String> got = new LinkedHashSet<>();
            for (Doc b : core.byField(SrcDocTypes.BID, "rfq", r.number())) if (!"DRAFT".equals(b.status()) && !"WITHDRAWN".equals(b.status())) got.add(Data.str(b.data(), "vendor"));
            for (Doc q : core.byField(SrcDocTypes.RFXRESP, "rfq", r.number())) if (!"DRAFT".equals(q.status())) got.add(Data.str(q.data(), "vendor"));
            invited += inv.size(); responded += got.stream().filter(inv::contains).count();
            if ("AWARDED".equals(r.status()) || "COMPLETED".equals(r.status())) {
                cycleDays += java.time.temporal.ChronoUnit.DAYS.between(dd, r.updatedAt().atZone(java.time.ZoneOffset.UTC).toLocalDate()); cycleN++;
                awardsByBuyer.merge(r.updatedBy() == null ? r.createdBy() : r.updatedBy(), 1L, Long::sum);
            }
        }
        long saved = 0;
        Map<String, Long> savedByBuyer = new LinkedHashMap<>();
        for (Doc s : core.all(SrcDocTypes.SAVING)) {
            if ("DRAFT".equals(s.status())) continue;
            long v = BigDecimal.valueOf(Data.lng(s.data(), "baselineUnitPrice") - Data.lng(s.data(), "negotiatedUnitPrice")).multiply(Data.dec(s.data(), "annualQty")).setScale(0, RoundingMode.HALF_UP).longValue();
            saved += v; savedByBuyer.merge(s.createdBy(), v, Long::sum);
        }
        List<Map<String, Object>> expiring = new ArrayList<>();
        for (Doc c : core.all(SrcDocTypes.CONTRACT, "ACTIVE")) {
            LocalDate vt = SrcCore.date(Data.str(c.data(), "validTo"));
            if (!vt.isBefore(core.today()) && !vt.isAfter(core.today().plusDays(Math.max(1, core.config().number(SrcConfigKeys.EXPIRY_DAYS, "*"))))) expiring.add(Data.mapOf("contract", c.number(), "vendor", Data.str(c.data(), "vendor"), "validTo", vt.toString()));
        }
        return Data.mapOf("from", from.toString(), "to", to.toString(), "eventsByStatus", byStatus, "averageCycleDays", cycleN == 0 ? null : (cycleDays * 10 / cycleN) / 10.0, "awardedOrCompleted", cycleN,
                "invitations", invited, "responses", responded, "participationBp", invited == 0 ? null : responded * 10_000 / invited, "awardsByBuyer", awardsByBuyer, "savingsAnnualised", saved, "savingsByBuyer", savedByBuyer,
                "pendingRegistrations", (long) core.all(SrcDocTypes.SUPPLIER_REG, "UNDER_REVIEW").size() + core.all(SrcDocTypes.SUPPLIER_REG, "SUBMITTED").size(), "openQuestions", (long) core.all(SrcB2.QA, "OPEN").size(), "expiringContracts", expiring);
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringList(Doc d, String key) {
        Object v = d.data().get(key);
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> l) for (Object o : l) out.add(String.valueOf(o));
        return out;
    }
}
