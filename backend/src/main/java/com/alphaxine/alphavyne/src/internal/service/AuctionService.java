package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reverse auctions (SRC-002): invited suppliers bid a unit price downwards in timed rounds. The server clock decides what is open; a bid in the last minutes extends the
 * round (overtime, limited); what a supplier sees of the ranking is configured per auction; further rounds take the best N suppliers forward; the award creates the
 * contract. Rankings are plain arithmetic on integer prices (ties go to the earlier bid).
 */
@Service
public class AuctionService {
    private final SrcCore core;
    private final OnboardingService onboarding;

    public AuctionService(SrcCore core, OnboardingService onboarding) {
        this.core = core;
        this.onboarding = onboarding;
    }

    static Instant instant(String s) {
        try { return Instant.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Times look like 2026-12-01T10:00:00Z (UTC)."); }
    }

    @SuppressWarnings("unchecked")
    static List<String> list(Doc d, String key) { return d.data().get(key) instanceof List<?> l ? new ArrayList<>((List<String>) l) : new ArrayList<>(); }

    // ---- save and actions -----------------------------------------------------------------------------------------------------------------

    public Doc saveAuction(Doc d) {
        List<String> errors = new ArrayList<>();
        try { instant(Data.str(d.data(), "startAt")); } catch (PlatformException e) { errors.addAll(e.errors()); }
        if (Data.lng(d.data(), "durationMinutes") <= 0) errors.add("The round length must be above zero.");
        if (Data.lng(d.data(), "startPrice") <= 0) errors.add("The starting price must be above zero.");
        if (new java.math.BigDecimal(String.valueOf(d.data().get("qty"))).signum() <= 0) errors.add("The quantity must be above zero.");
        long dec = d.data().get("minDecrementBp") == null ? 0 : Data.lng(d.data(), "minDecrementBp");
        if (dec < 0 || dec > 5000) errors.add("The smallest improvement must be between 0 and 5000 basis points.");
        if (d.data().get("reservePrice") != null && Data.lng(d.data(), "reservePrice") > Data.lng(d.data(), "startPrice")) errors.add("The reserve price cannot be above the starting price.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Transactional
    public Doc actAuction(Doc a, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "invite" -> {
                String vendor = Data.str(params, "vendor");
                if (!core.master().businessPartnerHasRole(vendor, "VENDOR")) throw new PlatformException.Invalid("Business partner " + vendor + " does not have the role VENDOR.");
                String blocked = onboarding.inviteBlocker(vendor, core.config().bool(SrcConfigKeys.REQUIRE_QUALIFIED, "*"));
                if (blocked != null) throw new PlatformException.Invalid(blocked);
                List<String> inv = list(a, "invitees");
                if (inv.contains(vendor)) throw new PlatformException.Invalid("Vendor " + vendor + " is already invited.");
                inv.add(vendor);
                return a.put("invitees", inv);
            }
            case "schedule" -> {
                if (list(a, "invitees").size() < 2) throw new PlatformException.Invalid("An auction needs at least two invited suppliers.");
                Instant start = instant(Data.str(a.data(), "startAt"));
                if (!start.isAfter(core.now())) throw new PlatformException.Invalid("The start time is in the past.");
                return a.put("round", 1L).put("roundVendors", list(a, "invitees")).put("extensions", 0L).put("endAt", start.plus(Duration.ofMinutes(Data.lng(a.data(), "durationMinutes"))).toString());
            }
            case "open_now" -> {
                Instant now = core.now();
                return a.put("startAt", now.toString()).put("endAt", now.plus(Duration.ofMinutes(Data.lng(a.data(), "durationMinutes"))).toString());
            }
            case "close_now" -> { return a.put("endAt", core.now().toString()); }
            case "next_round" -> {
                int topN = (int) Data.lng(params, "topN");
                Instant start = instant(Data.str(params, "startAt"));
                if (!start.isAfter(core.now())) throw new PlatformException.Invalid("The start time is in the past.");
                if (topN < 2) throw new PlatformException.Invalid("At least two suppliers must go through to another round.");
                List<Map<String, Object>> rank = ranking(a);
                if (rank.size() < topN) throw new PlatformException.Invalid("Only " + rank.size() + " suppliers bid in this round.");
                List<String> next = new ArrayList<>();
                for (int i = 0; i < topN; i++) next.add(String.valueOf(rank.get(i).get("vendor")));
                long best = Data.lng(rank.get(0), "price");
                return a.put("round", Data.lng(a.data(), "round") + 1).put("roundVendors", next).put("extensions", 0L).put("startAt", start.toString())
                        .put("durationMinutes", Data.lng(params, "durationMinutes")).put("startPrice", best)
                        .put("endAt", start.plus(Duration.ofMinutes(Data.lng(params, "durationMinutes"))).toString());
            }
            case "award" -> { return award(a, params, by); }
            default -> { return a; }
        }
    }

    // ---- time -----------------------------------------------------------------------------------------------------------------------------

    /** Moves a scheduled auction to LIVE and a live one to CLOSED when the clock says so. Run before every read and bid. */
    @Transactional
    public Doc refresh(String number) {
        Doc a = core.store().findForUpdate(SrcDocTypes.AUCTION, number).orElseThrow(() -> new PlatformException.NotFound("Auction " + number + " not found."));
        Instant now = core.now();
        if ("SCHEDULED".equals(a.status()) && !now.isBefore(instant(Data.str(a.data(), "startAt")))) {
            a = core.save(a.withStatus("LIVE"), "system.clock");
        }
        if ("LIVE".equals(a.status()) && !now.isBefore(instant(Data.str(a.data(), "endAt")))) {
            a = core.save(a.withStatus("CLOSED"), "system.clock");
        }
        return a;
    }

    // ---- bidding ----------------------------------------------------------------------------------------------------------------------------

    public List<Doc> bids(Doc a) {
        List<Doc> out = new ArrayList<>();
        for (Doc b : core.byField(SrcDocTypes.AUCBID, "auction", a.number())) out.add(b);
        out.sort(Comparator.comparing(Doc::number));
        return out;
    }

    /** Each supplier's best bid of the current round, best first; ties go to the earlier bid. */
    public List<Map<String, Object>> ranking(Doc a) {
        long round = Data.lng(a.data(), "round");
        Map<String, Doc> best = new LinkedHashMap<>();
        for (Doc b : bids(a)) {
            if (Data.lng(b.data(), "round") != round) continue;
            String v = Data.str(b.data(), "vendor");
            Doc cur = best.get(v);
            if (cur == null || Data.lng(b.data(), "price") < Data.lng(cur.data(), "price")) best.put(v, b);
        }
        List<Doc> sorted = new ArrayList<>(best.values());
        sorted.sort(Comparator.comparingLong((Doc b) -> Data.lng(b.data(), "price")).thenComparing(b -> Data.str(b.data(), "at")).thenComparing(Doc::number));
        List<Map<String, Object>> out = new ArrayList<>();
        int i = 0;
        for (Doc b : sorted) out.add(Data.mapOf("rank", ++i, "vendor", Data.str(b.data(), "vendor"), "price", Data.lng(b.data(), "price"), "at", Data.str(b.data(), "at"), "bid", b.number()));
        return out;
    }

    @Transactional
    public Map<String, Object> bid(String number, String vendor, long price, String actor) {
        refresh(number);
        Doc a = core.store().findForUpdate(SrcDocTypes.AUCTION, number).orElseThrow();
        if (!"LIVE".equals(a.status())) throw new PlatformException.Conflict("Auction " + number + " is " + a.status() + "; bids are only accepted while it is live.");
        if (!list(a, "roundVendors").contains(vendor)) throw new PlatformException.Forbidden("Vendor " + vendor + " is not taking part in this round of auction " + number + ".");
        long start = Data.lng(a.data(), "startPrice");
        List<String> errors = new ArrayList<>();
        if (price <= 0) errors.add("The price must be above zero.");
        if (price >= start) errors.add("A bid must be below the starting price (" + start + ").");
        long round = Data.lng(a.data(), "round");
        long mine = 0;
        for (Doc b : bids(a)) if (Data.lng(b.data(), "round") == round && vendor.equals(Data.str(b.data(), "vendor"))) mine = mine == 0 ? Data.lng(b.data(), "price") : Math.min(mine, Data.lng(b.data(), "price"));
        if (mine > 0) {
            long dec = a.data().get("minDecrementBp") == null ? 0 : Data.lng(a.data(), "minDecrementBp");
            long step = Math.max(1, (mine * dec + 9_999) / 10_000);
            if (price > mine - step) errors.add("A new bid must be at least " + step + " below your last bid of " + mine + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Instant now = core.now();
        Instant end = instant(Data.str(a.data(), "endAt"));
        boolean extended = false;
        long window = a.data().get("extendWindowMinutes") != null ? Data.lng(a.data(), "extendWindowMinutes") : core.config().number(SrcConfigKeys.AUC_WINDOW, "*");
        long add = a.data().get("extendMinutes") != null ? Data.lng(a.data(), "extendMinutes") : core.config().number(SrcConfigKeys.AUC_EXTEND, "*");
        long max = a.data().get("maxExtensions") != null ? Data.lng(a.data(), "maxExtensions") : core.config().number(SrcConfigKeys.AUC_MAX_EXT, "*");
        long ext = Data.lng(a.data(), "extensions");
        if (window > 0 && add > 0 && ext < max && Duration.between(now, end).compareTo(Duration.ofMinutes(window)) <= 0) {
            end = end.plus(Duration.ofMinutes(add));
            ext++;
            extended = true;
        }
        Doc rec = core.insert(SrcDocTypes.AUCBID, "RECORDED", null, vendor, null, 0, Data.mapOf("auction", number, "vendor", vendor, "round", round, "price", price, "at", now.toString()), actor);
        core.save(a.put("endAt", end.toString()).put("extensions", ext), actor);
        List<Map<String, Object>> rank = ranking(core.store().find(SrcDocTypes.AUCTION, number).orElseThrow());
        int myRank = 0;
        for (Map<String, Object> r : rank) if (vendor.equals(r.get("vendor"))) myRank = (int) Data.lng(r, "rank");
        return Data.mapOf("bid", rec.number(), "rank", myRank, "extended", extended, "endAt", end.toString());
    }

    /** What one supplier sees: own bids and rank, and the best price only if the auction shows it. */
    @Transactional   // refresh() writes under a row lock; without this the self-invocation of refresh() bypasses the proxy and runs outside any transaction
    public Map<String, Object> supplierView(String number, String vendor) {
        Doc a = refresh(number);
        if (!list(a, "invitees").contains(vendor)) throw new PlatformException.Forbidden("You are not invited to auction " + number + ".");
        String vis = Data.str(a.data(), "visibility");
        List<Map<String, Object>> rank = ranking(a);
        Map<String, Object> out = Data.mapOf("auction", a.number(), "title", Data.str(a.data(), "title"), "status", a.status(), "round", Data.lng(a.data(), "round"), "material", Data.str(a.data(), "material"),
                "qty", a.data().get("qty"), "uom", Data.str(a.data(), "uom"), "currency", Data.str(a.data(), "currency"), "startPrice", Data.lng(a.data(), "startPrice"), "startAt", Data.str(a.data(), "startAt"), "endAt", Data.str(a.data(), "endAt"),
                "visibility", vis, "participating", list(a, "roundVendors").contains(vendor));
        List<Map<String, Object>> mine = new ArrayList<>();
        for (Doc b : bids(a)) if (vendor.equals(Data.str(b.data(), "vendor"))) mine.add(Data.mapOf("round", Data.lng(b.data(), "round"), "price", Data.lng(b.data(), "price"), "at", Data.str(b.data(), "at")));
        out.put("myBids", mine);
        if (!"SEALED".equals(vis)) {
            for (Map<String, Object> r : rank) if (vendor.equals(r.get("vendor"))) out.put("myRank", r.get("rank"));
            if ("RANK_AND_BEST".equals(vis) && !rank.isEmpty()) out.put("bestPrice", rank.get(0).get("price"));
            out.put("bidders", rank.size());
        }
        return out;
    }

    /** Everything, for the buyer. */
    @Transactional   // refresh() writes under a row lock; without this the self-invocation of refresh() bypasses the proxy and runs outside any transaction
    public Map<String, Object> buyerView(String number) {
        Doc a = refresh(number);
        List<Map<String, Object>> all = new ArrayList<>();
        for (Doc b : bids(a)) all.add(Data.mapOf("bid", b.number(), "round", Data.lng(b.data(), "round"), "vendor", Data.str(b.data(), "vendor"), "price", Data.lng(b.data(), "price"), "at", Data.str(b.data(), "at")));
        return Data.mapOf("auction", a.number(), "status", a.status(), "round", Data.lng(a.data(), "round"), "endAt", Data.str(a.data(), "endAt"), "extensions", Data.lng(a.data(), "extensions"),
                "invitees", list(a, "invitees"), "roundVendors", list(a, "roundVendors"), "ranking", ranking(a), "bids", all, "startPrice", Data.lng(a.data(), "startPrice"), "reservePrice", a.data().get("reservePrice"));
    }

    /** Auctions a supplier is invited to (own rows only). */
    @Transactional   // refresh() writes under a row lock; without this the self-invocation of refresh() bypasses the proxy and runs outside any transaction
    public List<Map<String, Object>> forVendor(String vendor) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc a : core.all(SrcDocTypes.AUCTION)) {
            if (!list(a, "invitees").contains(vendor) || "DRAFT".equals(a.status()) || "CANCELLED".equals(a.status())) continue;
            out.add(supplierView(a.number(), vendor));
        }
        return out;
    }

    // ---- award --------------------------------------------------------------------------------------------------------------------------------

    private Doc award(Doc a, Map<String, Object> params, Principal by) {
        List<Map<String, Object>> rank = ranking(a);
        if (rank.isEmpty()) throw new PlatformException.Invalid("Nobody bid in the last round; there is nothing to award.");
        String vendor = Data.str(params, "vendor") == null ? String.valueOf(rank.get(0).get("vendor")) : Data.str(params, "vendor");
        Map<String, Object> chosen = rank.stream().filter(r -> vendor.equals(r.get("vendor"))).findFirst().orElseThrow(() -> new PlatformException.Invalid("Vendor " + vendor + " has no bid in the last round."));
        long price = Data.lng(chosen, "price");
        String justification = Data.str(params, "justification");
        boolean notBest = !vendor.equals(String.valueOf(rank.get(0).get("vendor")));
        boolean aboveReserve = a.data().get("reservePrice") != null && price > Data.lng(a.data(), "reservePrice");
        if ((notBest || aboveReserve) && justification == null) throw new PlatformException.Invalid("A justification is required: " + (notBest ? "the winner is not the best bid" : "the best bid is above the reserve price") + ".");
        var validTo = SrcCore.date(Data.str(params, "contractValidTo"));
        if (validTo.isBefore(core.today())) throw new PlatformException.Invalid("The contract end date is in the past.");
        String number = core.next("SRC_CONTRACT");
        Map<String, Object> line = Data.mapOf("lineNo", 1L, "material", Data.str(a.data(), "material"), "uom", Data.str(a.data(), "uom"), "price", price, "maxQty", a.data().get("qty"));
        Map<String, Object> cdata = new LinkedHashMap<>();
        cdata.put("companyCode", a.companyCode()); cdata.put("vendor", vendor); cdata.put("currency", Data.str(a.data(), "currency")); cdata.put("docDate", core.today().toString());
        cdata.put("validFrom", core.today().toString()); cdata.put("validTo", validTo.toString()); cdata.put("note", "Awarded from auction " + a.number() + " (round " + Data.lng(a.data(), "round") + ")" + (justification == null ? "" : ", justification: " + justification));
        if (Data.str(a.data(), "rfq") != null) cdata.put("rfq", Data.str(a.data(), "rfq"));
        if (Data.str(a.data(), "category") != null) cdata.put("category", Data.str(a.data(), "category"));
        cdata.put("lines", List.of(line));
        var at = core.now();
        core.store().insert(new Doc(0, SrcDocTypes.CONTRACT, number, a.companyCode(), "ACTIVE", vendor, core.today(), Data.str(a.data(), "currency"), 0, cdata, by.username(), at, by.username(), at, 0));
        core.links().link(new DocumentRef("SRC_AUCTION", a.number()), new DocumentRef("SRC_CONTRACT", number), DocumentLinks.Kind.FOLLOW_ON, a.companyCode(), by.username());
        if (Data.str(a.data(), "rfq") != null) core.links().link(new DocumentRef("SRC_RFQ", Data.str(a.data(), "rfq")), new DocumentRef("SRC_AUCTION", a.number()), DocumentLinks.Kind.FOLLOW_ON, a.companyCode(), by.username());
        core.audit(by.username(), "AUCTION_AWARDED", SrcDocTypes.AUCTION, a.number(), "vendor " + vendor + " at " + price + ", contract " + number + (justification == null ? "" : ", justification: " + SrcCore.cut(justification, 200)));
        return a.put("awardedVendor", vendor).put("awardedPrice", price).put("contract", number);
    }
}
