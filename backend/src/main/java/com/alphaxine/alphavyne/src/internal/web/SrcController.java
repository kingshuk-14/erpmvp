package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.src.internal.service.SrcFlows;
import com.alphaxine.alphavyne.src.internal.service.SrcKit;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/src")
public class SrcController {
    private final SourcingService sourcing;
    private final DocEngine engine;
    private final SrcKit kit;
    private final SrcFlows flows;

    public SrcController(SourcingService sourcing, DocEngine engine, SrcKit kit, SrcFlows flows) {
        this.sourcing = sourcing;
        this.engine = engine;
        this.kit = kit;
        this.flows = flows;
    }

    private static LocalDate d(String s, LocalDate dflt) { return s == null || s.isBlank() ? dflt : LocalDate.parse(s); }

    private static String user() { return CurrentUser.require().username(); }

    /** The comparative statement as a file (CSV text in {@code content}). */
    @GetMapping("/rfq/{number}/comparison/export")
    @RequirePermission(SrcPermissions.COMPARISON_READ)
    public Map<String, Object> comparisonExport(@PathVariable("number") String number) {
        Doc rfq = engine.get("src", "RFQ", number, CurrentUser.require());
        return sourcing.exportComparison(rfq.number());
    }

    /** Questionnaire evaluation of an event: every response with section scores, knock-outs and the answers waiting for a manual score. */
    @GetMapping("/rfq/{number}/evaluation")
    @RequirePermission(SrcPermissions.COMPARISON_READ)
    public Map<String, Object> evaluation(@PathVariable("number") String number) {
        return kit.questionnaires().evaluationView(engine.get("src", "RFQ", number, CurrentUser.require()));
    }

    public record Scores(Map<String, Integer> scores) {}

    @PostMapping("/responses/{number}/scores")
    @RequirePermission(SrcPermissions.RESPONSE_SCORES)
    public Object enterScores(@PathVariable("number") String number, @RequestBody Scores body) {
        Map<Long, Integer> m = new java.util.LinkedHashMap<>();
        if (body.scores() != null) body.scores().forEach((k, v) -> m.put(Long.parseLong(k), v));
        return kit.questionnaires().enterScores(number, m, CurrentUser.require());
    }

    public record FollowUp(String rfxType, int topN, String title, String deadline) {}

    /** A draft RFP/RFQ that invites the best-scored suppliers of an evaluated RFI/RFP. */
    @PostMapping("/rfq/{number}/follow-up")
    @RequirePermission("src.rfq.create")
    public Doc followUp(@PathVariable("number") String number, @RequestBody FollowUp b) { return flows.followUp(number, b.rfxType(), b.topN(), b.title(), b.deadline(), CurrentUser.require()); }

    @GetMapping("/registrations/{number}/checklist")
    @RequirePermission(SrcPermissions.ONBOARDING_READ)
    public Map<String, Object> checklist(@PathVariable("number") String number) {
        engine.get("src", "SUPPLIER_REG", number, CurrentUser.require());
        return kit.onboarding().checklist(number);
    }

    @PostMapping("/onboarding/sweep")
    @RequirePermission(SrcPermissions.COMPLIANCE_SCAN)
    public Map<String, Object> onboardingSweep() { return kit.onboarding().sweep(kit.core().today(), user()); }

    @GetMapping("/auctions/{number}/live")
    @RequirePermission(SrcPermissions.AUCTION_READ_LIVE)
    public Map<String, Object> auctionLive(@PathVariable("number") String number) {
        engine.get("src", "AUCTION", number, CurrentUser.require());
        return kit.auctions().buyerView(number);
    }

    @GetMapping("/contracts/expiring")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public List<com.alphaxine.alphavyne.src.internal.service.ContractService.Expiring> expiring(@RequestParam(name = "days", defaultValue = "90") int days) { return kit.contracts().expiring(days); }

    @PostMapping("/contracts/sweep")
    @RequirePermission(SrcPermissions.CONTRACT_SWEEP)
    public Map<String, Object> contractSweep() { return kit.contracts().sweep(kit.core().today(), user()); }

    @PostMapping("/scorecards/run")
    @RequirePermission(SrcPermissions.SCORECARD_RUN)
    public List<Doc> runScorecards(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "vendor", required = false) String vendor) {
        LocalDate t = d(to, kit.core().today());
        return kit.performance().runScorecards(d(from, t.minusMonths(12)), t, vendor, user());
    }

    @PostMapping("/risk/refresh")
    @RequirePermission(SrcPermissions.RISK_RUN)
    public List<Doc> refreshRisk() { return kit.performance().refreshRisk(user()); }

    @GetMapping("/risk/overview")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public List<Map<String, Object>> riskOverview() { return kit.performance().riskOverview(); }

    @GetMapping("/analytics/spend")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public Map<String, Object> spend(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "company", required = false) String company) {
        LocalDate t = d(to, kit.core().today());
        return kit.insight().spend(d(from, t.minusMonths(12)), t, company);
    }

    @GetMapping("/analytics/compliance")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public Map<String, Object> compliance(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "company", required = false) String company) {
        LocalDate t = d(to, kit.core().today());
        return kit.insight().compliance(d(from, t.minusMonths(12)), t, company);
    }

    @PostMapping("/analytics/scan")
    @RequirePermission(SrcPermissions.COMPLIANCE_SCAN)
    public Map<String, Object> scan(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        LocalDate t = d(to, kit.core().today());
        return kit.insight().scan(d(from, t.minusMonths(12)), t, user());
    }

    @GetMapping("/analytics/savings")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public Map<String, Object> savings() { return kit.insight().savings(); }

    @GetMapping("/analytics/esg")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public Map<String, Object> esg(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        LocalDate t = d(to, kit.core().today());
        return kit.insight().esg(d(from, t.minusMonths(12)), t);
    }

    @GetMapping("/suppliers/{vendor}/360")
    @RequirePermission(SrcPermissions.SUPPLIER360_READ)
    public Map<String, Object> supplier360(@PathVariable("vendor") String vendor) { return kit.insight().supplier360(vendor); }

    @GetMapping("/shortlist")
    @RequirePermission(SrcPermissions.SHORTLIST_READ)
    public List<Map<String, Object>> shortlist(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "category", required = false) String category, @RequestParam(name = "limit", defaultValue = "10") int limit) {
        return kit.insight().shortlist(material, category, limit);
    }

    @GetMapping("/benchmark")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public Map<String, Object> benchmark(@RequestParam("material") String material, @RequestParam(name = "offered", required = false) Long offered) { return kit.insight().benchmark(material, offered); }

    @GetMapping("/should-cost")
    @RequirePermission(SrcPermissions.ANALYTICS_READ)
    public Map<String, Object> shouldCost(@RequestParam("material") long material, @RequestParam("conversion") long conversion, @RequestParam(name = "overheadBp", defaultValue = "0") long overheadBp,
                                          @RequestParam(name = "marginBp", defaultValue = "0") long marginBp, @RequestParam(name = "logisticsBp", defaultValue = "0") long logisticsBp) {
        return kit.insight().shouldCost(material, conversion, overheadBp, marginBp, logisticsBp);
    }

    /** Comparative statement of an RFQ: prices per line, scores and ranking. Needs the RFQ to be readable by the caller (company scope). */
    @GetMapping("/rfq/{number}/comparison")
    @RequirePermission(SrcPermissions.COMPARISON_READ)
    public SourcingService.Comparison comparison(@PathVariable("number") String number) {
        Principal p = CurrentUser.require();
        Doc rfq = engine.get("src", "RFQ", number, p);   // read permission and company scope
        return sourcing.compare(rfq.number());
    }
}
