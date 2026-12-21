package com.alphaxine.alphavyne.src.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.masterdata.api.VendorRegistry;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.AwardTerms;
import com.alphaxine.alphavyne.src.api.ContractPricing;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Sourcing business rules: supplier approval (creates the vendor in the shared business-partner master), RFQ invitation / bidding rules, weighted bid
 * comparison, award (contract creation, bid outcomes) and contract price lookup for purchasing. Runs inside the DocEngine's transactions.
 */
@Service
public class SourcingService implements ContractPricing, AwardTerms {
    public static final String CONTRACT_RANGE = "SRC_CONTRACT";
    private SrcB2Service b2;

    private SrcW3Service w3;

    /** Wave W3 rules (bid revisions and alternatives); optional so that the older constructions keep working. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setW3(SrcW3Service w3) { this.w3 = w3; }

    /** Wave B2 rules (sealed bids, total cost of ownership, rounds, team scoring); optional so that the older constructions keep working. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setB2(SrcB2Service b2) { this.b2 = b2; }

    private final RecordStores stores;
    private final NumberingApi numbering;
    private final DocumentLinks links;
    private final MasterDataDirectory master;
    private final VendorRegistry vendors;
    private final ConfigApi config;
    private final AuditLog audit;
    private final Clock clock;

    public SourcingService(RecordStores stores, NumberingApi numbering, DocumentLinks links, MasterDataDirectory master, VendorRegistry vendors, ConfigApi config,
                           AuditLog audit, Clock clock) {
        this.stores = stores;
        this.numbering = numbering;
        this.links = links;
        this.master = master;
        this.vendors = vendors;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("src"); }

    private Instant now() { return Instant.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private LocalDate today() { return LocalDate.now(clock); }

    static Doc rebuild(Doc d, String status, Map<String, Object> data, Principal by, Instant at) {
        return new Doc(d.id(), d.kind(), d.number(), d.companyCode(), status, d.partnerId(), d.docDate(), d.currency(), d.amount(), data, d.createdBy(), d.createdAt(),
                by == null ? d.updatedBy() : by.username(), at, d.version());
    }

    static long lineValue(BigDecimal qty, long unitPrice) {
        return qty.multiply(BigDecimal.valueOf(unitPrice)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    // ---- supplier registration -----------------------------------------------------------------------------------------------

    Doc onRegistration(Doc d, String action, Map<String, Object> params, Principal by) {
        if (!"approve".equals(action)) return d;
        if (by.username().equals(d.createdBy())) throw new PlatformException.Invalid("A registration cannot be approved by the person who entered it.");
        if (Data.str(d.data(), "partnerNumber") != null) throw new PlatformException.Conflict("A vendor was already created for this registration.");
        String number = vendors.createVendor(Data.str(d.data(), "legalName"), Data.str(d.data(), "country"), Data.str(d.data(), "taxId"), Data.str(d.data(), "contactEmail"), by.username());
        links.link(new DocumentRef("SRC_SUPPLIER_REG", d.number()), new DocumentRef("MD_BUSINESS_PARTNER", number), DocumentLinks.Kind.FOLLOW_ON, null, by.username());
        return d.put("partnerNumber", number);
    }

    // ---- RFQ -----------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    static List<String> invitees(Doc rfq) { return rfq.data().get("invitees") instanceof List<?> l ? new ArrayList<>((List<String>) l) : new ArrayList<>(); }

    Doc beforeSaveRfq(Doc d) {
        List<String> errors = new ArrayList<>();
        LocalDate issue = LocalDate.parse(Data.str(d.data(), "docDate")), deadline = LocalDate.parse(Data.str(d.data(), "deadline"));
        if (deadline.isBefore(issue)) errors.add("The response deadline cannot be before the issue date.");
        Doc cat = Data.str(d.data(), "category") == null ? null : store().find("ref." + SrcDocTypes.CATEGORY, Data.str(d.data(), "category")).orElse(null);
        String type = Data.str(d.data(), "rfxType");
        if (type == null) type = cat != null && Data.str(cat.data(), "defaultRfxType") != null ? Data.str(cat.data(), "defaultRfxType") : "RFQ";
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("rfxType", type);
        if (Data.str(data, "questionnaire") == null && cat != null && Data.str(cat.data(), "defaultQuestionnaire") != null
                && store().find(SrcDocTypes.QNAIRE, Data.str(cat.data(), "defaultQuestionnaire")).filter(q -> "ACTIVE".equals(q.status())).isPresent()) data.put("questionnaire", Data.str(cat.data(), "defaultQuestionnaire"));
        if ("RFQ".equals(type) && Data.lines(data).isEmpty()) errors.add("A request for quotation needs at least one line; an RFI or RFP may be questionnaire-only.");
        if ("RFI".equals(type) && !Data.lines(data).isEmpty()) errors.add("An RFI asks questions and takes no price lines; use an RFP or RFQ to collect prices.");
        if (Data.str(data, "questionnaire") != null && !"ACTIVE".equals(store().find(SrcDocTypes.QNAIRE, Data.str(data, "questionnaire")).map(Doc::status).orElse(""))) errors.add("Questionnaire " + Data.str(data, "questionnaire") + " is not active.");
        if ("RFI".equals(type) && Data.str(data, "questionnaire") == null) errors.add("An RFI needs a questionnaire (set one here or as the default of its category).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.withData(data);
    }

    static boolean isRfq(Doc rfq) { return !"RFI".equals(Data.str(rfq.data(), "rfxType")) && !"RFP".equals(Data.str(rfq.data(), "rfxType")); }

    private Doc category(Doc rfq) { return Data.str(rfq.data(), "category") == null ? null : store().find("ref." + SrcDocTypes.CATEGORY, Data.str(rfq.data(), "category")).orElse(null); }

    Doc onRfq(Doc rfq, String action, Map<String, Object> params, Principal by) {
        switch (action) {
            case "invite" -> {
                String vendor = Data.str(params, "vendor");
                if (!master.businessPartnerHasRole(vendor, "VENDOR")) throw new PlatformException.Invalid("Business partner " + vendor + " does not have the role VENDOR.");
                List<String> inv = invitees(rfq);
                if (inv.contains(vendor)) throw new PlatformException.Invalid("Vendor " + vendor + " is already invited.");
                inv.add(vendor);
                return rfq.put("invitees", inv);
            }
            case "publish" -> {
                if (invitees(rfq).isEmpty()) throw new PlatformException.Invalid("Invite at least one supplier before publishing.");
                if (LocalDate.parse(Data.str(rfq.data(), "deadline")).isBefore(today())) throw new PlatformException.Invalid("The response deadline is in the past.");
                return rfq;
            }
            case "close" -> {
                if (b2 != null && b2.sealedActive(rfq)) return rfq;   // sealed: nothing is looked at before the opening
                Comparison c = compare(rfq.number());
                long amount = c.recommendedBid() == null ? 0 : c.bids().stream().filter(b -> b.bid().equals(c.recommendedBid())).findFirst().map(BidRow::total).orElse(0L);
                return rfq.withAmount(amount);
            }
            case "complete" -> {
                if (isRfq(rfq)) throw new PlatformException.Invalid("An RFQ ends with an award or is cancelled; only an RFI or RFP can be completed without one.");
                return rfq;
            }
            case "award" -> { return award(rfq, params, by); }
            default -> { return rfq; }
        }
    }

    // ---- bids ------------------------------------------------------------------------------------------------------------------

    Doc beforeSaveBid(Doc d, Principal by) {
        Doc rfq = store().find(SrcDocTypes.RFQ, Data.str(d.data(), "rfq")).orElseThrow();
        List<String> errors = new ArrayList<>();
        if (!"PUBLISHED".equals(rfq.status())) errors.add("RFQ " + rfq.number() + " is " + rfq.status() + " and does not accept bids.");
        if (!rfq.companyCode().equals(d.companyCode())) errors.add("The bid's company code must match the RFQ (" + rfq.companyCode() + ").");
        if (!Data.str(rfq.data(), "currency").equals(d.currency())) errors.add("The bid currency must match the RFQ currency (" + Data.str(rfq.data(), "currency") + ").");
        String vendor = Data.str(d.data(), "vendor");
        if (!invitees(rfq).contains(vendor)) errors.add("Vendor " + vendor + " was not invited to RFQ " + rfq.number() + ".");
        if (LocalDate.parse(Data.str(rfq.data(), "deadline")).isBefore(today())) errors.add("The response deadline of RFQ " + rfq.number() + " has passed.");
        for (Doc o : store().list(RecordStore.Query.of(SrcDocTypes.BID).data("rfq", rfq.number()).limit(1000))) {
            if (o.number().equals(d.number()) || "WITHDRAWN".equals(o.status()) || "REJECTED".equals(o.status())) continue;
            if (b2 != null && b2.superseded(o, rfq)) continue;
            if (vendor.equals(Data.str(o.data(), "vendor")) && w3 != null && w3.parallelOk(d, o)) continue;
            if (vendor.equals(Data.str(o.data(), "vendor"))) errors.add("Vendor " + vendor + " already has bid " + o.number() + " for this RFQ (withdraw it first).");
        }
        long ts = d.data().get("technicalScore") == null ? 0 : Data.lng(d.data(), "technicalScore");
        if (ts < 0 || ts > 100) errors.add("The technical score must be between 0 and 100.");
        if (Data.lng(d.data(), "leadTimeDays") < 0) errors.add("The lead time cannot be negative.");
        Map<Long, Map<String, Object>> rfqLines = lineIndex(rfq);
        long total = 0;
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long no = Data.lng(l, "rfqLine");
            Map<String, Object> rl = rfqLines.get(no);
            if (rl == null) { errors.add("RFQ " + rfq.number() + " has no line " + no + "."); continue; }
            if (!seen.add(no)) errors.add("RFQ line " + no + " is priced twice.");
            total += lineValue(Data.dec(rl, "qty"), Data.lng(l, "unitPrice"));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("complete", seen.size() == rfqLines.size());
        data.put("total", total);
        Doc out = d.withData(data).withAmount(total);
        return b2 == null ? out : b2.stampBid(out, rfq, false);
    }

    Doc onBid(Doc bid, String action, Map<String, Object> params, Principal by) {
        if ("submit".equals(action)) {
            Doc checked = beforeSaveBid(bid, by);
            if (b2 != null) bid = b2.stampBid(checked, store().find(SrcDocTypes.RFQ, Data.str(bid.data(), "rfq")).orElseThrow(), true);
        }
        if ("score".equals(action)) {
            long s = Data.lng(params, "technicalScore");
            if (s < 0 || s > 100) throw new PlatformException.Invalid("The technical score must be between 0 and 100.");
            Doc rfq = store().find(SrcDocTypes.RFQ, Data.str(bid.data(), "rfq")).orElseThrow();
            if (!"PUBLISHED".equals(rfq.status()) && !"CLOSED".equals(rfq.status())) throw new PlatformException.Conflict("RFQ " + rfq.number() + " is " + rfq.status() + "; scores can no longer be changed.");
            return bid.put("technicalScore", s);
        }
        if ("withdraw".equals(action)) {
            Doc rfq = store().find(SrcDocTypes.RFQ, Data.str(bid.data(), "rfq")).orElseThrow();
            if (!"PUBLISHED".equals(rfq.status())) throw new PlatformException.Conflict("A bid can only be withdrawn while RFQ " + rfq.number() + " is open for bids (it is " + rfq.status() + ").");
        }
        return bid;
    }

    private static Map<Long, Map<String, Object>> lineIndex(Doc rfq) {
        Map<Long, Map<String, Object>> m = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(rfq.data())) m.put(Data.lng(l, "lineNo"), l);
        return m;
    }

    // ---- comparison ------------------------------------------------------------------------------------------------------------------

    public record Weights(long price, long technical, long delivery, long sustainability, long performance) {}

    public record BidRow(String bid, String vendor, String status, boolean complete, long total, int leadTimeDays, long technical, long priceScoreBp, long technicalScoreBp,
                         long deliveryScoreBp, long weightedBp, Integer rank, List<Long> linePrices, long sustainabilityScoreBp, long performanceScoreBp, boolean disqualified, String technicalSource) {}

    public record Comparison(String rfq, String currency, Weights weights, List<Map<String, Object>> lines, List<BidRow> bids, String recommendedBid, String rfxType, List<Map<String, Object>> responses) {}

    public Weights weights(String company) {
        Weights w = new Weights(config.number(SrcConfigKeys.W_PRICE, company), config.number(SrcConfigKeys.W_TECH, company), config.number(SrcConfigKeys.W_DELIVERY, company),
                config.number(SrcConfigKeys.W_SUSTAIN, company), config.number(SrcConfigKeys.W_PERF, company));
        if (w.price() < 0 || w.technical() < 0 || w.delivery() < 0 || w.sustainability() < 0 || w.performance() < 0 || w.price() + w.technical() + w.delivery() + w.sustainability() + w.performance() != 10_000) {
            throw new PlatformException.Invalid("The scoring weights (config src.score.*) must be non-negative and add up to 10000 basis points; they are "
                    + w.price() + " + " + w.technical() + " + " + w.delivery() + " + " + w.sustainability() + " + " + w.performance() + ".");
        }
        return w;
    }

    /** Weighted comparative statement of the submitted bids of an RFQ. Only bids that price every line are ranked. Pure arithmetic on integers (basis points). */
    public Comparison compare(String rfqNumber) { return compare(rfqNumber, true); }

    Comparison compare(String rfqNumber, boolean gate) {
        Doc rfq = store().find(SrcDocTypes.RFQ, rfqNumber).orElseThrow(() -> new PlatformException.NotFound("RFQ " + rfqNumber + " not found."));
        if (gate && b2 != null) b2.requireOpened(rfq);
        Weights w = weights(rfq.companyCode());
        Map<Long, Map<String, Object>> lines = lineIndex(rfq);
        List<Doc> bids = new ArrayList<>();
        for (Doc b : store().list(RecordStore.Query.of(SrcDocTypes.BID).data("rfq", rfq.number()).limit(1000))) if ("SUBMITTED".equals(b.status()) || "AWARDED".equals(b.status()) || "REJECTED".equals(b.status())) bids.add(b);
        bids.sort(Comparator.comparing(Doc::number));
        if (b2 != null) {   // best and final offers: only the latest round of a vendor counts
            Map<String, Long> latest = new LinkedHashMap<>();
            for (Doc b : bids) latest.merge(Data.str(b.data(), "vendor"), Data.lng(b.data(), "round"), Math::max);
            bids.removeIf(b -> Data.lng(b.data(), "round") < latest.get(Data.str(b.data(), "vendor")));
        }
        Map<String, Long> totals = new LinkedHashMap<>();
        for (Doc b : bids) totals.put(b.number(), b2 == null ? Data.lng(b.data(), "total") : b2.comparisonTotal(rfq, b));
        long minTotal = Long.MAX_VALUE;
        int minLead = Integer.MAX_VALUE;
        for (Doc b : bids) {
            if (!Boolean.TRUE.equals(b.data().get("complete"))) continue;
            minTotal = Math.min(minTotal, totals.get(b.number()));
            minLead = Math.min(minLead, (int) Math.max(1, Data.lng(b.data(), "leadTimeDays")));
        }
        Map<String, Doc> scoredResponses = new LinkedHashMap<>();
        for (Doc r : store().list(RecordStore.Query.of(SrcDocTypes.RFXRESP).data("rfq", rfq.number()).limit(1000))) if ("SCORED".equals(r.status())) scoredResponses.put(Data.str(r.data(), "vendor"), r);
        List<BidRow> rows = new ArrayList<>();
        for (Doc b : bids) {
            String vendor = Data.str(b.data(), "vendor");
            Doc resp = scoredResponses.get(vendor);
            boolean disq = resp != null && Data.bool(resp.data(), "disqualified");
            boolean complete = Boolean.TRUE.equals(b.data().get("complete")) && !disq;
            long total = totals.get(b.number());
            long lead = Data.lng(b.data(), "leadTimeDays");
            long tech = b.data().get("technicalScore") == null ? 0 : Data.lng(b.data(), "technicalScore");
            long ts = tech * 100;
            String source = b.data().get("technicalScore") == null ? "NONE" : "EVALUATOR";
            Long team = b2 == null ? null : b2.teamScore(rfq, b.number());
            if (team != null) { tech = team; ts = team * 100; source = "TEAM"; }
            if (resp != null) { ts = Data.lng(resp.data(), "scoreBp"); tech = (ts + 50) / 100; source = "QUESTIONNAIRE"; }
            long ps = complete && total > 0 ? ratio(minTotal, total) : 0;
            long ds = complete ? ratio(minLead, Math.max(1, lead)) : 0;
            long sus = 0, perf = 0;
            if (w.sustainability() > 0) sus = store().list(RecordStore.Query.of(SrcDocTypes.SUPPROFILE).data("vendor", vendor).limit(2)).stream().findFirst().filter(p -> p.data().get("esgScore") != null).map(p -> Data.lng(p.data(), "esgScore") * 100).orElse(0L);
            if (w.performance() > 0) perf = store().list(RecordStore.Query.of(SrcDocTypes.SCORECARD).data("vendor", vendor).limit(20)).stream().filter(c -> "CURRENT".equals(c.status())).findFirst().map(c -> Data.lng(c.data(), "overall") * 100).orElse(0L);
            long weighted = complete ? (w.price() * ps + w.technical() * ts + w.delivery() * ds + w.sustainability() * sus + w.performance() * perf + 5_000) / 10_000 : 0;
            List<Long> prices = new ArrayList<>();
            Map<Long, Long> byLine = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(b.data())) byLine.put(Data.lng(l, "rfqLine"), Data.lng(l, "unitPrice"));
            for (Long no : lines.keySet()) prices.add(byLine.get(no));
            rows.add(new BidRow(b.number(), vendor, b.status(), complete, total, (int) lead, tech, ps, ts, ds, weighted, null, prices, sus, perf, disq, source));
        }
        List<BidRow> ranked = rows.stream().filter(BidRow::complete).sorted(Comparator.comparingLong(BidRow::weightedBp).reversed().thenComparingLong(BidRow::total).thenComparing(BidRow::bid)).toList();
        Map<String, Integer> rank = new LinkedHashMap<>();
        for (int i = 0; i < ranked.size(); i++) rank.put(ranked.get(i).bid(), i + 1);
        List<BidRow> out = rows.stream().map(r -> new BidRow(r.bid(), r.vendor(), r.status(), r.complete(), r.total(), r.leadTimeDays(), r.technical(), r.priceScoreBp(), r.technicalScoreBp(),
                r.deliveryScoreBp(), r.weightedBp(), rank.get(r.bid()), r.linePrices(), r.sustainabilityScoreBp(), r.performanceScoreBp(), r.disqualified(), r.technicalSource())).toList();
        List<Map<String, Object>> lineView = new ArrayList<>();
        lines.forEach((no, l) -> lineView.add(Data.mapOf("lineNo", no, "material", Data.str(l, "material"), "qty", l.get("qty"), "uom", Data.str(l, "uom"))));
        List<Map<String, Object>> respRows = new ArrayList<>();
        List<Doc> byScore = new ArrayList<>(scoredResponses.values());
        byScore.sort(Comparator.comparingLong((Doc r) -> Data.bool(r.data(), "disqualified") ? -1 : Data.lng(r.data(), "scoreBp")).reversed().thenComparing(Doc::number));
        int rk = 0;
        for (Doc r : byScore) {
            boolean dq = Data.bool(r.data(), "disqualified");
            respRows.add(Data.mapOf("response", r.number(), "vendor", Data.str(r.data(), "vendor"), "scoreBp", Data.lng(r.data(), "scoreBp"), "disqualified", dq, "rank", dq ? null : ++rk, "sectionScoresBp", r.data().get("sectionScoresBp")));
        }
        return new Comparison(rfq.number(), Data.str(rfq.data(), "currency"), w, lineView, out, ranked.isEmpty() ? null : ranked.get(0).bid(), Data.str(rfq.data(), "rfxType") == null ? "RFQ" : Data.str(rfq.data(), "rfxType"), respRows);
    }

    /** The comparative statement as a CSV file (one row per bid: prices, scores, rank), for the audit file. */
    public Map<String, Object> exportComparison(String rfqNumber) {
        Comparison c = compare(rfqNumber);
        StringBuilder sb = new StringBuilder();
        sb.append("Comparative statement,").append(c.rfq()).append(",weights price/technical/delivery/sustainability/performance (bp),").append(c.weights().price()).append('/').append(c.weights().technical()).append('/').append(c.weights().delivery())
                .append('/').append(c.weights().sustainability()).append('/').append(c.weights().performance()).append('\n');
        sb.append("Rank,Bid,Vendor,Status,Complete,Total,Lead time days,Technical,Technical source,Price score bp,Technical score bp,Delivery score bp,Sustainability score bp,Performance score bp,Weighted bp,Disqualified\n");
        for (BidRow r : c.bids()) {
            sb.append(r.rank() == null ? "" : r.rank()).append(',').append(r.bid()).append(',').append(r.vendor()).append(',').append(r.status()).append(',').append(r.complete()).append(',').append(r.total()).append(',').append(r.leadTimeDays()).append(',')
                    .append(r.technical()).append(',').append(r.technicalSource()).append(',').append(r.priceScoreBp()).append(',').append(r.technicalScoreBp()).append(',').append(r.deliveryScoreBp()).append(',').append(r.sustainabilityScoreBp()).append(',')
                    .append(r.performanceScoreBp()).append(',').append(r.weightedBp()).append(',').append(r.disqualified()).append('\n');
        }
        sb.append("Recommended,").append(c.recommendedBid() == null ? "" : c.recommendedBid()).append('\n');
        return Data.mapOf("filename", "comparison-" + c.rfq() + ".csv", "mediaType", "text/csv", "content", sb.toString());
    }

    /** a * 10000 / b rounded half up, in basis points. */
    static long ratio(long a, long b) { return (a * 10_000 + b / 2) / b; }

    // ---- award ------------------------------------------------------------------------------------------------------------------

    private Doc award(Doc rfq, Map<String, Object> params, Principal by) {
        if ("RFI".equals(Data.str(rfq.data(), "rfxType"))) throw new PlatformException.Invalid("An RFI cannot be awarded; complete it and follow up with an RFP or RFQ.");
        Doc bid = store().findForUpdate(SrcDocTypes.BID, Data.str(params, "bid")).orElseThrow();
        if (!rfq.number().equals(Data.str(bid.data(), "rfq"))) throw new PlatformException.Invalid("Bid " + bid.number() + " belongs to RFQ " + Data.str(bid.data(), "rfq") + ", not " + rfq.number() + ".");
        if (!"SUBMITTED".equals(bid.status())) throw new PlatformException.Invalid("Bid " + bid.number() + " is " + bid.status() + " and cannot be awarded.");
        if (!Boolean.TRUE.equals(bid.data().get("complete"))) throw new PlatformException.Invalid("Bid " + bid.number() + " does not price every RFQ line; it cannot be awarded.");
        LocalDate validTo = LocalDate.parse(Data.str(params, "contractValidTo"));
        if (validTo.isBefore(today())) throw new PlatformException.Invalid("The contract end date is in the past.");
        Comparison cmp = compare(rfq.number());
        BidRow chosen = cmp.bids().stream().filter(r -> r.bid().equals(bid.number())).findFirst().orElseThrow();
        String justification = Data.str(params, "justification");
        if (chosen.disqualified()) throw new PlatformException.Invalid("The supplier of bid " + bid.number() + " was disqualified by a knock-out question; it cannot be awarded.");
        Doc cat = category(rfq);
        long minBids = cat == null || cat.data().get("minBids") == null ? 0 : Data.lng(cat.data(), "minBids");
        long submitted = cmp.bids().stream().filter(r -> "SUBMITTED".equals(r.status())).count();
        if (submitted < minBids && justification == null) throw new PlatformException.Invalid("Category " + Data.str(rfq.data(), "category") + " expects at least " + minBids + " bids and only " + submitted + " were submitted: a justification is required.");
        if (chosen.rank() == null || chosen.rank() != 1) {
            if (justification == null) throw new PlatformException.Invalid("Bid " + bid.number() + " is ranked " + chosen.rank() + ", not first (" + cmp.recommendedBid() + "): a justification is required to award it.");
        }
        Instant at = now();
        String number = numbering.next(CONTRACT_RANGE, "*", 0);
        List<Map<String, Object>> clines = new ArrayList<>();
        Map<Long, Long> prices = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(bid.data())) prices.put(Data.lng(l, "rfqLine"), Data.lng(l, "unitPrice"));
        int n = 0;
        for (Map<String, Object> rl : Data.lines(rfq.data())) {
            n++;
            Map<String, Object> cl = Data.mapOf("lineNo", (long) n, "material", Data.str(rl, "material"), "uom", Data.str(rl, "uom"), "price", prices.get(Data.lng(rl, "lineNo")), "maxQty", rl.get("qty"));
            if (Data.str(rl, "material") == null) cl.remove("material");
            if (Data.str(rl, "description") != null) cl.put("description", Data.str(rl, "description"));
            clines.add(cl);
        }
        Map<String, Object> cdata = new LinkedHashMap<>();
        cdata.put("companyCode", rfq.companyCode()); cdata.put("vendor", Data.str(bid.data(), "vendor")); cdata.put("currency", Data.str(rfq.data(), "currency"));
        cdata.put("docDate", today().toString()); cdata.put("validFrom", today().toString()); cdata.put("validTo", validTo.toString()); cdata.put("rfq", rfq.number());
        cdata.put("note", "Awarded from bid " + bid.number() + (justification == null ? "" : " (justification: " + justification + ")"));
        if (Data.str(bid.data(), "paymentTerms") != null) cdata.put("paymentTerms", Data.str(bid.data(), "paymentTerms"));
        cdata.put("leadTimeDays", Data.lng(bid.data(), "leadTimeDays"));
        if (Data.str(rfq.data(), "category") != null) cdata.put("category", Data.str(rfq.data(), "category"));
        cdata.put("lines", clines);
        store().insert(new Doc(0, SrcDocTypes.CONTRACT, number, rfq.companyCode(), "ACTIVE", Data.str(bid.data(), "vendor"), today(), Data.str(rfq.data(), "currency"), 0, cdata,
                by.username(), at, by.username(), at, 0));
        store().update(rebuild(bid, "AWARDED", bid.data(), by, at));
        for (Doc o : store().list(RecordStore.Query.of(SrcDocTypes.BID).data("rfq", rfq.number()).limit(1000))) {
            if (o.number().equals(bid.number()) || !"SUBMITTED".equals(o.status())) continue;
            Doc lock = store().findForUpdate(SrcDocTypes.BID, o.number()).orElseThrow();
            store().update(rebuild(lock, "REJECTED", lock.data(), by, at));
        }
        links.link(new DocumentRef("SRC_RFQ", rfq.number()), new DocumentRef("SRC_BID", bid.number()), DocumentLinks.Kind.FOLLOW_ON, rfq.companyCode(), by.username());
        links.link(new DocumentRef("SRC_BID", bid.number()), new DocumentRef("SRC_CONTRACT", number), DocumentLinks.Kind.FOLLOW_ON, rfq.companyCode(), by.username());
        links.link(new DocumentRef("SRC_RFQ", rfq.number()), new DocumentRef("SRC_CONTRACT", number), DocumentLinks.Kind.FOLLOW_ON, rfq.companyCode(), by.username());
        audit.record(AuditEvent.of(by.username(), "src", "RFQ_AWARDED", "SRC_RFQ", rfq.number()).withDetail("bid " + bid.number() + " rank " + chosen.rank() + ", contract " + number
                + (justification == null ? "" : ", justification: " + justification)));
        return rfq.put("awardedBid", bid.number()).put("contract", number);
    }

    // ---- contracts --------------------------------------------------------------------------------------------------------------------

    Doc beforeSaveContract(Doc d) {
        List<String> errors = new ArrayList<>();
        if (LocalDate.parse(Data.str(d.data(), "validTo")).isBefore(LocalDate.parse(Data.str(d.data(), "validFrom")))) errors.add("Valid until cannot be before valid from.");
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) if (Data.str(l, "material") != null && !seen.add(Data.str(l, "material"))) errors.add("Material " + Data.str(l, "material") + " appears twice in the contract.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Override public long valueCap(String contract) { return b2 == null ? 0 : store().find(SrcDocTypes.CONTRACT, contract).map(b2::valueCap).orElse(0L); }

    @Override
    public Optional<Contract> contract(String number) {
        return store().find(SrcDocTypes.CONTRACT, number).map(d -> {
            List<ContractLine> lines = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(d.data())) lines.add(new ContractLine(Data.str(l, "material"), Data.str(l, "uom"), Data.lng(l, "price"), l.get("maxQty") == null ? 0 : Data.dec(l, "maxQty").movePointRight(3).longValue()));
            return new Contract(d.number(), Data.str(d.data(), "vendor"), d.companyCode(), d.currency(), LocalDate.parse(Data.str(d.data(), "validFrom")), LocalDate.parse(Data.str(d.data(), "validTo")), d.status(), lines);
        });
    }

    @Override
    public List<ScheduleLine> schedule(String contract) {
        Doc d = store().find(SrcDocTypes.CONTRACT, contract).orElseThrow(() -> new PlatformException.Invalid("Contract " + contract + " does not exist."));
        List<ScheduleLine> out = new ArrayList<>();
        if (d.data().get("schedule") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked") Map<String, Object> x = (Map<String, Object>) m;
            out.add(new ScheduleLine(Data.lng(x, "lineNo"), Data.str(x, "material"), Data.str(x, "uom"), LocalDate.parse(Data.str(x, "date")), Data.lng(x, "qtyMilli"), Data.str(x, "status"), Data.str(x, "po")));
        }
        return out;
    }

    @Override
    public void markScheduleReleased(String contract, List<Long> lineNos, String po, String actor) {
        Doc d = store().find(SrcDocTypes.CONTRACT, contract).orElseThrow(() -> new PlatformException.Invalid("Contract " + contract + " does not exist."));
        List<Map<String, Object>> sched = new ArrayList<>();
        if (d.data().get("schedule") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) { @SuppressWarnings("unchecked") Map<String, Object> x = new LinkedHashMap<>((Map<String, Object>) m); sched.add(x); }
        for (long no : lineNos) {
            Map<String, Object> x = sched.stream().filter(s -> Data.lng(s, "lineNo") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("Contract " + contract + " has no schedule line " + no + "."));
            if (!"OPEN".equals(Data.str(x, "status"))) throw new PlatformException.Conflict("Schedule line " + no + " of " + contract + " is " + Data.str(x, "status") + ", not OPEN.");
            x.put("status", "RELEASED"); x.put("po", po);
        }
        Map<String, Object> data = new LinkedHashMap<>(d.data());
        data.put("schedule", sched);
        if (!store().update(rebuild(d, d.status(), data, null, java.time.Instant.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MICROS)))) throw new PlatformException.Conflict("Contract " + contract + " was changed by someone else; retry.");
    }

    @Override
    public long priceFor(String contract, String vendor, String material, LocalDate on) {
        Contract c = contract(contract).orElseThrow(() -> new PlatformException.Invalid("Contract " + contract + " does not exist."));
        if (!"ACTIVE".equals(c.status())) throw new PlatformException.Invalid("Contract " + contract + " is " + c.status() + ", not ACTIVE.");
        if (!c.vendor().equals(vendor)) throw new PlatformException.Invalid("Contract " + contract + " is with vendor " + c.vendor() + ", not " + vendor + ".");
        if (on.isBefore(c.validFrom()) || on.isAfter(c.validTo())) throw new PlatformException.Invalid("Contract " + contract + " is valid " + c.validFrom() + " to " + c.validTo() + "; not on " + on + ".");
        return c.lines().stream().filter(l -> material.equals(l.material())).findFirst().map(ContractLine::price)
                .orElseThrow(() -> new PlatformException.Invalid("Material " + material + " is not part of contract " + contract + "."));
    }

    @Override
    public Optional<Award> award(String event) {
        return store().find(SrcDocTypes.RFQ, event).filter(r -> "AWARDED".equals(r.status())).map(rfq -> {
            Doc bid = store().find(SrcDocTypes.BID, Data.str(rfq.data(), "awardedBid")).orElseThrow();
            Map<Long, Long> prices = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(bid.data())) prices.put(Data.lng(l, "rfqLine"), Data.lng(l, "unitPrice"));
            List<AwardTerms.Line> lines = new ArrayList<>();
            for (Map<String, Object> rl : Data.lines(rfq.data())) lines.add(new AwardTerms.Line(Data.str(rl, "material"), Data.str(rl, "uom"), com.alphaxine.alphavyne.platform.common.records.Qty.milli(rl, "qty"), prices.get(Data.lng(rl, "lineNo"))));
            return new Award(rfq.number(), rfq.companyCode(), Data.str(rfq.data(), "plant"), Data.str(bid.data(), "vendor"), Data.str(rfq.data(), "currency"), bid.number(), Data.str(rfq.data(), "contract"),
                    Data.str(bid.data(), "paymentTerms"), (int) Data.lng(bid.data(), "leadTimeDays"), lines);
        });
    }
}
