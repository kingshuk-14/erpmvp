package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW1;
import com.alphaxine.alphavyne.src.api.SrcW3;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Wave W3 Sourcing rules: bid revision and alternatives (SRC-006), the exact award optimiser (SRC-011), task dependencies (SRC-002) and supplier change requests (SRC-023). */
@Service
public class SrcW3Service {
    private final SrcCore core;
    private final SrcB2Service b2;
    private final EventPublisher events;
    private final List<com.alphaxine.alphavyne.platform.masterdata.api.PartnerContactUpdater> updaters;

    public SrcW3Service(SrcCore core, SrcB2Service b2, EventPublisher events, List<com.alphaxine.alphavyne.platform.masterdata.api.PartnerContactUpdater> updaters) { this.core = core; this.b2 = b2; this.events = events; this.updaters = updaters; }

    private boolean on(String key) { return core.config().bool(key, null); }

    public boolean handles(String kind) { return SrcW3.SUPPLIER_CHANGE.equals(kind); }

    // ---- SRC-006 bid revision and alternatives -----------------------------------------------------------------------------------------------------

    /** Checks and stamps the revision and alternative fields of a bid being saved. Returns the bid to save. */
    public Doc bidSave(Doc d) {
        String rev = Data.str(d.data(), "revisionOf"), alt = Data.str(d.data(), "alternativeOf");
        if (rev == null && alt == null) return d;
        List<String> errors = new ArrayList<>();
        if (rev != null && !on(SrcW3.CFG_REVISIONS)) errors.add("Bid revision is switched off (configuration " + SrcW3.CFG_REVISIONS + ").");
        if (alt != null && !on(SrcW3.CFG_ALTERNATIVES)) errors.add("Alternative bids are switched off (configuration " + SrcW3.CFG_ALTERNATIVES + ").");
        if (rev != null && alt != null) errors.add("A bid is either a revision or an alternative, not both.");
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        if (errors.isEmpty() && rev != null) {
            Doc old = core.store().find(SrcDocTypes.BID, rev).orElse(null);
            if (old == null) errors.add("Bid " + rev + " does not exist.");
            else {
                if (!"SUBMITTED".equals(old.status())) errors.add("Bid " + rev + " is " + old.status() + "; only a submitted bid can be revised.");
                if (!Data.str(old.data(), "rfq").equals(Data.str(d.data(), "rfq")) || !Data.str(old.data(), "vendor").equals(Data.str(d.data(), "vendor"))) errors.add("A revision must be for the same event and the same supplier as the bid " + rev + ".");
                data.put("revision", old.data().get("revision") == null ? 2L : Data.lng(old.data(), "revision") + 1);
                if (Data.str(old.data(), "alternativeOf") != null) data.put("alternativeOf", Data.str(old.data(), "alternativeOf"));
                if (Data.str(old.data(), "alternativeLabel") != null && Data.str(data, "alternativeLabel") == null) data.put("alternativeLabel", Data.str(old.data(), "alternativeLabel"));
            }
        }
        if (errors.isEmpty() && alt != null) {
            Doc main = core.store().find(SrcDocTypes.BID, alt).orElse(null);
            if (main == null) errors.add("Bid " + alt + " does not exist.");
            else {
                if (Data.str(main.data(), "alternativeOf") != null) errors.add("Bid " + alt + " is itself an alternative; name the main bid.");
                if (!List.of("DRAFT", "SUBMITTED").contains(main.status())) errors.add("Bid " + alt + " is " + main.status() + "; an alternative needs a live main bid.");
                if (!Data.str(main.data(), "rfq").equals(Data.str(d.data(), "rfq")) || !Data.str(main.data(), "vendor").equals(Data.str(d.data(), "vendor"))) errors.add("An alternative must be for the same event and the same supplier as the bid " + alt + ".");
            }
            if (Data.str(d.data(), "alternativeLabel") == null) errors.add("Say what the alternative offers (alternative label).");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withData(data);
    }

    /** True when {@code other} (a live bid of the same supplier and event) does not block the saving of {@code d}: the bid it revises, or an alternative on either side. */
    public boolean parallelOk(Doc d, Doc other) {
        if (other.number().equals(Data.str(d.data(), "revisionOf"))) return true;
        if (Data.str(d.data(), "alternativeOf") != null && on(SrcW3.CFG_ALTERNATIVES)) return true;
        return Data.str(other.data(), "alternativeOf") != null && on(SrcW3.CFG_ALTERNATIVES);
    }

    /** After a bid is submitted: the bid it revises is withdrawn and kept as history, and alternatives of the old main bid follow the new one. */
    public void bidSubmitted(Doc bid, Principal by) {
        String rev = Data.str(bid.data(), "revisionOf");
        if (rev == null) return;
        Doc old = core.store().find(SrcDocTypes.BID, rev).orElseThrow();
        if ("SUBMITTED".equals(old.status())) {
            Map<String, Object> m = new LinkedHashMap<>(old.data());
            m.put("supersededBy", bid.number());
            core.save(new Doc(old.id(), old.kind(), old.number(), old.companyCode(), "WITHDRAWN", old.partnerId(), old.docDate(), old.currency(), old.amount(), m, old.createdBy(), old.createdAt(), old.updatedBy(), old.updatedAt(), old.version()), by.username());
        }
        for (Doc a : core.byField(SrcDocTypes.BID, "alternativeOf", old.number())) {
            if (a.number().equals(bid.number())) continue;
            Map<String, Object> m = new LinkedHashMap<>(a.data());
            m.put("alternativeOf", bid.number());
            core.save(a.withData(m), by.username());
        }
        core.audit(by.username(), "BID_REVISED", SrcDocTypes.BID, bid.number(), "replaces " + old.number());
    }

    /** The bids of one supplier for an event: the history of revisions and the alternatives. */
    public Map<String, Object> bidHistory(String rfq, String vendor) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc b : core.byField(SrcDocTypes.BID, "rfq", rfq)) {
            if (!vendor.equals(Data.str(b.data(), "vendor"))) continue;
            rows.add(Data.mapOf("bid", b.number(), "status", b.status(), "revision", b.data().get("revision") == null ? 1L : Data.lng(b.data(), "revision"), "revisionOf", Data.str(b.data(), "revisionOf"), "alternativeOf", Data.str(b.data(), "alternativeOf"),
                    "alternativeLabel", Data.str(b.data(), "alternativeLabel"), "supersededBy", Data.str(b.data(), "supersededBy"), "total", b.amount()));
        }
        rows.sort(Comparator.comparing(r -> (String) r.get("bid")));
        return Data.mapOf("rfq", rfq, "vendor", vendor, "bids", rows);
    }

    // ---- SRC-002 task dependencies -----------------------------------------------------------------------------------------------------------------

    private static List<String> ids(String csv) {
        List<String> out = new ArrayList<>();
        if (csv != null) for (String p : csv.split(",")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }

    public Doc taskSave(Doc d) {
        List<String> deps = ids(Data.str(d.data(), "dependsOn"));
        if (deps.isEmpty()) return d;
        if (!on(SrcW3.CFG_TASK_DEPS)) throw new PlatformException.Invalid("Task dependencies are switched off (configuration " + SrcW3.CFG_TASK_DEPS + ").");
        List<String> errors = new ArrayList<>();
        for (String dep : deps) {
            Doc t = core.store().find(SrcW1.TASK, dep).orElse(null);
            if (t == null) errors.add("Task " + dep + " does not exist.");
            else if (!Data.str(t.data(), "rfq").equals(Data.str(d.data(), "rfq"))) errors.add("Task " + dep + " belongs to another event.");
            else if (dep.equals(d.number())) errors.add("A task cannot depend on itself.");
        }
        if (errors.isEmpty() && reaches(deps, d.number(), new LinkedHashSet<>())) errors.add("The dependencies of " + d.number() + " form a circle.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private boolean reaches(List<String> from, String target, Set<String> seen) {
        for (String n : from) {
            if (n.equals(target)) return true;
            if (!seen.add(n)) continue;
            Doc t = core.store().find(SrcW1.TASK, n).orElse(null);
            if (t != null && reaches(ids(Data.str(t.data(), "dependsOn")), target, seen)) return true;
        }
        return false;
    }

    public Doc taskAction(Doc d, String action) {
        if (!"done".equals(action) || !on(SrcW3.CFG_TASK_DEPS)) return d;
        List<String> open = new ArrayList<>();
        for (String dep : ids(Data.str(d.data(), "dependsOn"))) {
            Doc t = core.store().find(SrcW1.TASK, dep).orElse(null);
            if (t != null && !"DONE".equals(t.status()) && !"CANCELLED".equals(t.status())) open.add(dep);
        }
        if (!open.isEmpty()) throw new PlatformException.Conflict("Task " + d.number() + " waits for " + String.join(", ", open) + ".");
        return d;
    }

    // ---- SRC-023 supplier change requests ----------------------------------------------------------------------------------------------------------

    public Doc changeSave(Doc d, Principal by, boolean creating) {
        if (!on(SrcW3.CFG_CHANGES)) throw new PlatformException.Conflict("Supplier change requests are switched off (configuration " + SrcW3.CFG_CHANGES + ").");
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        if (creating || Data.str(data, "requestedBy") == null) data.put("requestedBy", by.username());
        return d.withData(data);
    }

    public Doc changeAction(Doc d, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "callback" -> {
                if (by.username().equals(Data.str(d.data(), "requestedBy"))) throw new PlatformException.Conflict("The call-back must be recorded by someone other than the requester.");
                return d.put("callbackBy", by.username());
            }
            case "approve" -> {
                if (by.username().equals(Data.str(d.data(), "requestedBy"))) throw new PlatformException.Conflict("A change request is approved by someone other than the requester.");
                String kind = Data.str(d.data(), "changeKind");
                if (on(SrcW3.CFG_BANK_CALLBACK) && ("BANK".equals(kind) || "TAX".equals(kind)) && Data.str(d.data(), "callbackBy") == null) throw new PlatformException.Conflict("A " + kind.toLowerCase(java.util.Locale.ROOT) + " change needs a recorded call-back verification before it is approved.");
                Doc out = d.put("decidedBy", by.username());
                if (on(SrcW3.CFG_CHANGE_APPLY) && ("PROFILE".equals(kind) || "CONTACT".equals(kind))) {
                    String f = Data.str(d.data(), "fieldName");
                    if (!List.of("name", "email", "phone").contains(f)) throw new PlatformException.Conflict("The system applies only the fields name, email and phone; apply \"" + f + "\" by hand and switch the automatic application off for this request.");
                    if (updaters.isEmpty()) throw new PlatformException.Conflict("The master data cannot be changed from here (no updater available).");
                    updaters.get(0).updateContact(d.partnerId(), f, Data.str(d.data(), "proposedValue"), by.username());
                    out = out.put("applied", true);
                }
                events.publish("src.supplier_change.approved", null, Data.mapOf("request", d.number(), "vendor", d.partnerId(), "changeKind", kind, "fieldName", Data.str(d.data(), "fieldName")));
                return out;
            }
            case "reject" -> { return d.put("decidedBy", by.username()); }
            default -> { return d; }
        }
    }

    // ---- SRC-011 exact award optimiser -------------------------------------------------------------------------------------------------------------

    private record Offer(String vendor, String bid, long price) {}

    private record Plan(long unallocatedBp, long cost, List<String> vendors) {
        boolean betterThan(Plan o) {
            if (o == null) return true;
            if (unallocatedBp != o.unallocatedBp) return unallocatedBp < o.unallocatedBp;
            if (cost != o.cost) return cost < o.cost;
            if (vendors.size() != o.vendors.size()) return vendors.size() < o.vendors.size();
            return String.join(",", vendors).compareTo(String.join(",", o.vendors)) < 0;
        }
    }

    /**
     * The cheapest split of a closed event within two limits: the largest share of one line a single supplier may get (basis points) and the largest number of suppliers in all (0 = no limit). Exact: every combination of suppliers is considered
     * (branch and bound; a combination is dropped as soon as even all the remaining suppliers could not make it better), and within one combination each line takes the cheapest offers first up to the share limit, which is optimal for a
     * linear price. Fewest unallocated shares first, then the lowest total, then the fewest suppliers. Proposes only; creates no award.
     */
    public Map<String, Object> optimiseExact(String rfqNumber, long maxShareBp, long maxSuppliers) {
        Doc rfq = core.store().find(SrcDocTypes.RFQ, rfqNumber).orElseThrow(() -> new PlatformException.NotFound("Event " + rfqNumber + " not found."));
        if (!List.of("CLOSED", "AWARDED").contains(rfq.status())) throw new PlatformException.Invalid("Event " + rfqNumber + " is " + rfq.status() + "; optimise a closed event.");
        b2.requireOpened(rfq);
        if (maxShareBp <= 0 || maxShareBp > 10_000) throw new PlatformException.Invalid("The largest share is 1 to 10000 basis points.");
        if (maxSuppliers < 0) throw new PlatformException.Invalid("The largest number of suppliers is 0 (no limit) or more.");
        List<Doc> bids = new ArrayList<>();
        for (Doc b : core.byField(SrcDocTypes.BID, "rfq", rfqNumber)) if ("SUBMITTED".equals(b.status()) && !b2.superseded(b, rfq)) bids.add(b);
        List<Long> lineNos = new ArrayList<>();
        List<Long> qtys = new ArrayList<>();
        long n = 0;
        for (Map<String, Object> line : Data.lines(rfq.data())) { n++; lineNos.add(line.get("lineNo") == null ? n : Data.lng(line, "lineNo")); qtys.add(Qty.milli(line, "qty")); }
        // per line: the cheapest offer of each supplier (a supplier's alternative bids compete with its main bid)
        List<List<Offer>> offers = new ArrayList<>();
        Set<String> vendorSet = new LinkedHashSet<>();
        for (long no : lineNos) {
            Map<String, Offer> best = new LinkedHashMap<>();
            for (Doc b : bids) for (Map<String, Object> bl : Data.lines(b.data())) {
                if (Data.lng(bl, "rfqLine") != no || Data.lng(bl, "unitPrice") <= 0) continue;
                String v = Data.str(b.data(), "vendor");
                Offer o = new Offer(v, b.number(), Data.lng(bl, "unitPrice"));
                Offer cur = best.get(v);
                if (cur == null || o.price() < cur.price() || (o.price() == cur.price() && o.bid().compareTo(cur.bid()) < 0)) best.put(v, o);
            }
            List<Offer> l = new ArrayList<>(best.values());
            l.sort(Comparator.comparingLong(Offer::price).thenComparing(Offer::vendor));
            offers.add(l);
            for (Offer o : l) vendorSet.add(o.vendor());
        }
        long cap = core.config().number(SrcW3.CFG_EXACT_MAX, null) > 0 ? core.config().number(SrcW3.CFG_EXACT_MAX, null) : 20;
        if (vendorSet.size() > cap) throw new PlatformException.Invalid(vendorSet.size() + " suppliers bid; the exact method takes at most " + cap + " (configuration " + SrcW3.CFG_EXACT_MAX + "). Use the greedy proposal.");
        List<String> vendors = new ArrayList<>(vendorSet);
        vendors.sort(Comparator.naturalOrder());
        int k = maxSuppliers == 0 ? vendors.size() : (int) Math.min(maxSuppliers, vendors.size());
        Plan lower = evaluate(new LinkedHashSet<>(vendors), offers, qtys, maxShareBp, null);   // all suppliers: no combination can be better
        Plan[] best = new Plan[1];
        long[] nodes = {0};
        search(vendors, 0, new ArrayList<>(), k, offers, qtys, maxShareBp, lower, best, nodes);
        Set<String> chosen = new LinkedHashSet<>(best[0] == null ? List.of() : best[0].vendors());
        List<Map<String, Object>> rows = new ArrayList<>(), unallocated = new ArrayList<>(), split = new ArrayList<>();
        long total = 0, baseline = 0;
        List<Map<String, Object>> sink = rows;
        evaluate(chosen, offers, qtys, maxShareBp, new Object[] {lineNos, rows, unallocated, split});
        for (Map<String, Object> r : sink) total += Data.lng(r, "value");
        for (int i = 0; i < offers.size(); i++) if (!offers.get(i).isEmpty()) baseline += Qty.value(qtys.get(i), offers.get(i).get(0).price());
        return Data.mapOf("rfq", rfqNumber, "method", "EXACT", "maxShareBp", maxShareBp, "maxSuppliers", maxSuppliers, "rows", rows, "suppliers", new ArrayList<>(chosen), "totalValue", total, "cheapestEverywhereValue", baseline, "costOfLimits", total - baseline,
                "unallocated", unallocated, "splitAwardLines", split, "combinationsTried", nodes[0], "note", "Exact within the limits and offers shown; a proposal only. Check the unallocated shares, then create a split award from the lines.");
    }

    private void search(List<String> vendors, int from, List<String> cur, int k, List<List<Offer>> offers, List<Long> qtys, long maxShare, Plan lower, Plan[] best, long[] nodes) {
        nodes[0]++;
        if (!cur.isEmpty()) {
            Plan p = evaluate(new LinkedHashSet<>(cur), offers, qtys, maxShare, null);
            if (p.betterThan(best[0])) best[0] = p;
        }
        if (cur.size() >= k) return;
        for (int i = from; i < vendors.size(); i++) {
            cur.add(vendors.get(i));
            // bound: the chosen suppliers plus every later one is the best this branch can reach
            Set<String> reach = new LinkedHashSet<>(cur);
            for (int j = i + 1; j < vendors.size(); j++) reach.add(vendors.get(j));
            Plan bound = evaluate(reach, offers, qtys, maxShare, null);
            if (best[0] == null || bound.unallocatedBp() < best[0].unallocatedBp() || (bound.unallocatedBp() == best[0].unallocatedBp() && bound.cost() <= best[0].cost()))
                search(vendors, i + 1, cur, k, offers, qtys, maxShare, lower, best, nodes);
            cur.remove(cur.size() - 1);
        }
    }

    /** Fills every line from the cheapest offers of the given suppliers up to the share limit. With a sink, also writes the rows. */
    @SuppressWarnings("unchecked")
    private Plan evaluate(Set<String> allowed, List<List<Offer>> offers, List<Long> qtys, long maxShare, Object[] sink) {
        long unalloc = 0, cost = 0;
        Set<String> used = new LinkedHashSet<>();
        for (int i = 0; i < offers.size(); i++) {
            long remaining = 10_000;
            for (Offer o : offers.get(i)) {
                if (remaining <= 0) break;
                if (!allowed.contains(o.vendor())) continue;
                long share = Math.min(remaining, maxShare);
                remaining -= share;
                long value = Qty.value(qtys.get(i) * share / 10_000, o.price());
                cost += value;
                used.add(o.vendor());
                if (sink != null) {
                    long no = ((List<Long>) sink[0]).get(i);
                    ((List<Map<String, Object>>) sink[1]).add(Data.mapOf("rfqLine", no, "bid", o.bid(), "vendor", o.vendor(), "shareBp", share, "unitPrice", o.price(), "value", value));
                    ((List<Map<String, Object>>) sink[3]).add(Data.mapOf("rfqLine", no, "bid", o.bid(), "shareBp", share));
                }
            }
            if (remaining > 0) {
                unalloc += remaining;
                if (sink != null && !offers.get(i).isEmpty() || sink != null) ((List<Map<String, Object>>) sink[2]).add(Data.mapOf("rfqLine", ((List<Long>) sink[0]).get(i), "unallocatedBp", remaining));
            }
        }
        List<String> vs = new ArrayList<>(used);
        vs.sort(Comparator.naturalOrder());
        return new Plan(unalloc, cost, vs);
    }
}
