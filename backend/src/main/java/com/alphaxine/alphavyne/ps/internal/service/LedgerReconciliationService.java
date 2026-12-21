package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingLookup;
import com.alphaxine.alphavyne.mm.api.CostObjectIssues;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project System against the general ledger (WP-14, A-502): per project, the actual cost Project System holds by cost element versus what the ledger charged for the same
 * business documents, with the variance and where it comes from. READ ONLY: nothing is posted, booked, settled or corrected (A-502 rejects postings); the response says
 * {@code posts:false}.
 *
 * <p>How the two sides are tied. The ledger has no cost-centre dimension on its lines, so "the ledger on the project cost centre" is read through the business documents that
 * reach both sides: a goods issue to the project posts an accounting document (source mm:MM_MOVE:number, event GI_COST_OBJECT) and, in the same transaction, a project cost booking whose
 * source is "MM number". For every booking the ledger amount is the net expense of that accounting document. Everything else is classified, never guessed:
 * <ul>
 *   <li><b>unpostedInFi</b>: a project cost booking whose business document has no accounting document (booked directly in Project System, or the issue was never posted).</li>
 *   <li><b>unpostedInCo</b>: an accounting document of a goods issue to the project that no project cost booking refers to (the cost is in the ledger but not in project Controlling).</li>
 *   <li><b>controllingOnly</b>: booked labour. It has no ledger posting by design (A-760) and is listed, not compared.</li>
 *   <li><b>notAttributable</b>: bookings from other MM documents (service receipts post ONE accounting document for all their lines and cost objects) cannot be split per project and are listed, not compared.</li>
 *   <li><b>controllingDifferences</b>: bookings whose Controlling actual (CO cost-centre entry) differs from the booking, from the existing PS-to-Controlling check.</li>
 * </ul>
 * variance = project system total - ledger total over the compared bookings = unpostedInFi total - unpostedInCo total + amount differences of tied pairs.
 */
@Service
public class LedgerReconciliationService {
    /** Source type under which Materials registers the accounting document of a goods issue (MovementService.SOURCE_MOVE). */
    static final String MOVE_SOURCE_TYPE = "MM_MOVE";
    static final String UNASSIGNED = "(not in Project System)";
    private final RecordStores stores;
    private final ProjectService projects;
    private final PostingLookup ledger;
    private final CostObjectIssues issues;

    public LedgerReconciliationService(RecordStores stores, ProjectService projects, PostingLookup ledger, CostObjectIssues issues) {
        this.stores = stores;
        this.projects = projects;
        this.ledger = ledger;
        this.issues = issues;
    }

    private RecordStore store() { return stores.of("ps"); }

    @Transactional(readOnly = true)
    public Map<String, Object> report(String project) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        String company = prj.companyCode();
        List<CostIssue> mmIssues = new ArrayList<>();
        for (CostObjectIssues.Issue i : issues.postedIssues("PROJECT", project)) mmIssues.add(new CostIssue(i.number(), i.date() == null ? null : i.date().toString()));
        Set<String> movementNumbers = new HashSet<>();
        for (CostIssue i : mmIssues) movementNumbers.add(i.number());

        List<Doc> costs = new ArrayList<>(store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(50000)));
        costs.removeIf(c -> !"POSTED".equals(c.status()));
        costs.sort(Comparator.comparing(Doc::number));

        List<PostingLookup.Source> wanted = new ArrayList<>();
        for (CostIssue i : mmIssues) wanted.add(new PostingLookup.Source("mm", MOVE_SOURCE_TYPE, i.number(), BusinessEvents.GI_COST_OBJECT));
        Map<String, PostingLookup.Posted> posted = ledger.posted(company, wanted);

        Map<String, long[]> byElement = new TreeMap<>();   // element -> {ps, fi}
        List<Object> tied = new ArrayList<>(), unpostedInFi = new ArrayList<>(), unpostedInCo = new ArrayList<>(), controllingOnly = new ArrayList<>(), notAttributable = new ArrayList<>();
        Set<String> referenced = new HashSet<>();
        long psOnly = 0, fiOnly = 0, differences = 0, controllingOnlyTotal = 0, notAttributableTotal = 0;
        for (Doc c : costs) {
            String element = Data.str(c.data(), "costElement") == null ? "(none)" : Data.str(c.data(), "costElement");
            String source = Data.str(c.data(), "source");
            if (LabourCostService.SOURCE.equals(source)) {
                controllingOnly.add(Data.mapOf("booking", c.number(), "costElement", element, "amount", c.amount(), "reason", "Booked labour has no ledger posting by design (approval A-760)."));
                controllingOnlyTotal += c.amount();
                continue;
            }
            String ref = source != null && source.startsWith("MM ") ? source.substring(3).trim() : null;
            if (ref != null && !movementNumbers.contains(ref)) {
                notAttributable.add(Data.mapOf("booking", c.number(), "costElement", element, "amount", c.amount(), "source", source,
                        "reason", "Not a goods issue to this project. A service receipt posts one accounting document for all its lines and cost objects, so its ledger amount cannot be split per project."));
                notAttributableTotal += c.amount();
                continue;
            }
            long[] row = byElement.computeIfAbsent(element, k -> new long[2]);
            row[0] += c.amount();
            PostingLookup.Posted p = ref == null ? null : posted.get(new PostingLookup.Source("mm", MOVE_SOURCE_TYPE, ref, BusinessEvents.GI_COST_OBJECT).key());
            if (ref != null) referenced.add(ref);
            if (p == null) {
                unpostedInFi.add(Data.mapOf("booking", c.number(), "costElement", element, "amount", c.amount(), "source", source,
                        "reason", ref == null ? "No ledger document: the cost was booked directly in Project System." : "The goods issue " + ref + " has no accounting document."));
                psOnly += c.amount();
            } else {
                row[1] += p.expenseNet();
                long diff = c.amount() - p.expenseNet();
                differences += diff;
                tied.add(Data.mapOf("booking", c.number(), "costElement", element, "source", source, "psAmount", c.amount(), "accountingDocument", p.entryNumber(), "ledgerAmount", p.expenseNet(), "difference", diff, "reversed", p.reversed()));
            }
        }
        for (CostIssue i : mmIssues) {
            if (referenced.contains(i.number())) continue;
            PostingLookup.Posted p = posted.get(new PostingLookup.Source("mm", MOVE_SOURCE_TYPE, i.number(), BusinessEvents.GI_COST_OBJECT).key());
            if (p == null || p.expenseNet() == 0) continue;
            byElement.computeIfAbsent(UNASSIGNED, k -> new long[2])[1] += p.expenseNet();
            fiOnly += p.expenseNet();
            unpostedInCo.add(Data.mapOf("goodsIssue", i.number(), "date", i.date(), "accountingDocument", p.entryNumber(), "amount", p.expenseNet(),
                    "reason", "The ledger charged this goods issue to the project but Project System holds no cost booking for it."));
        }
        long ps = 0, fi = 0;
        List<Object> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : byElement.entrySet()) {
            ps += e.getValue()[0]; fi += e.getValue()[1];
            rows.add(Data.mapOf("costElement", e.getKey(), "psAmount", e.getValue()[0], "ledgerAmount", e.getValue()[1], "variance", e.getValue()[0] - e.getValue()[1]));
        }
        Map<String, Object> co = projects.reconcile(project);
        long variance = ps - fi;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("project", project);
        out.put("name", Data.str(prj.data(), "name"));
        out.put("companyCode", company);
        out.put("currency", prj.currency());
        out.put("costCentre", Data.str(prj.data(), "costCentre"));
        out.put("posts", false);
        out.put("banner", "Read only: this report posts, books and settles nothing. Differences are listed for Finance and the project controller to decide (approval A-502).");
        out.put("byElement", rows);
        out.put("psTotal", ps);
        out.put("ledgerTotal", fi);
        out.put("variance", variance);
        out.put("split", Data.mapOf("unpostedInFi", psOnly, "unpostedInCo", fiOnly, "amountDifferences", differences, "explained", variance == psOnly - fiOnly + differences));
        out.put("reconciled", variance == 0 && unpostedInFi.isEmpty() && unpostedInCo.isEmpty() && differences == 0 && ((List<?>) co.get("differences")).isEmpty());
        out.put("tied", tied);
        out.put("unpostedInFi", unpostedInFi);
        out.put("unpostedInCo", unpostedInCo);
        out.put("controllingDifferences", co.get("differences"));
        out.put("controllingOnly", controllingOnly);
        out.put("controllingOnlyTotal", controllingOnlyTotal);
        out.put("notAttributable", notAttributable);
        out.put("notAttributableTotal", notAttributableTotal);
        return out;
    }

    /** One row per project the caller may see: totals, the split and the number of items to look at. The caller passes the projects already filtered by company scope. */
    @Transactional(readOnly = true)
    public Map<String, Object> portfolio(List<Doc> projectDocs) {
        List<Object> rows = new ArrayList<>();
        long variance = 0, bad = 0;
        for (Doc p : projectDocs) {
            if ("CANCELLED".equals(p.status())) continue;
            Map<String, Object> r = report(p.number());
            @SuppressWarnings("unchecked") Map<String, Object> split = (Map<String, Object>) r.get("split");
            int items = ((List<?>) r.get("unpostedInFi")).size() + ((List<?>) r.get("unpostedInCo")).size() + ((List<?>) r.get("controllingDifferences")).size();
            rows.add(Data.mapOf("project", r.get("project"), "name", r.get("name"), "status", p.status(), "companyCode", r.get("companyCode"), "currency", r.get("currency"), "psTotal", r.get("psTotal"), "ledgerTotal", r.get("ledgerTotal"),
                    "variance", r.get("variance"), "unpostedInFi", split.get("unpostedInFi"), "unpostedInCo", split.get("unpostedInCo"), "itemsToReview", items, "reconciled", r.get("reconciled")));
            variance += ((Number) r.get("variance")).longValue();
            if (!Boolean.TRUE.equals(r.get("reconciled"))) bad++;
        }
        return Data.mapOf("posts", false, "banner", "Read only: this report posts, books and settles nothing (approval A-502).", "projects", rows, "projectsToReview", bad, "totalVariance", variance);
    }

    private record CostIssue(String number, String date) {}
}
