package com.alphaxine.alphavyne.qm.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.service.QmW4Flows;
import com.alphaxine.alphavyne.qm.internal.service.QmW4Service;
import com.alphaxine.alphavyne.qm.internal.service.QualityService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Gap wave 4 quality endpoints: analyses, master characteristic helpers, automatic usage decision, batch and notification-item flows. */
@RestController
@RequestMapping("/api/qm/w4")
public class QmW4Controller {
    private final QmW4Service w4;
    private final QmW4Flows flows;
    private final QualityService quality;

    public QmW4Controller(QmW4Service w4, QmW4Flows flows, QualityService quality) { this.w4 = w4; this.flows = flows; this.quality = quality; }

    private static LocalDate date(String s) { return s == null || s.isBlank() ? null : LocalDate.parse(s); }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    @GetMapping("/defects/pareto")
    @RequirePermission(QmDocTypes.P_ANALYSIS_READ)
    public Map<String, Object> pareto(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, @RequestParam(name = "material", required = false) String material,
            @RequestParam(name = "supplier", required = false) String supplier, @RequestParam(name = "defectClass", required = false) String defectClass) {
        return w4.defectPareto(date(from), date(to), blank(material), blank(supplier), blank(defectClass));
    }

    @GetMapping("/characteristics/history")
    @RequirePermission(QmDocTypes.P_ANALYSIS_READ)
    public Map<String, Object> history(@RequestParam("material") String material, @RequestParam("characteristic") String characteristic, @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to, @RequestParam(name = "supplier", required = false) String supplier) {
        return w4.characteristicHistory(material, characteristic, date(from), date(to), blank(supplier));
    }

    @GetMapping("/batches/{batch}")
    @RequirePermission(QmDocTypes.P_ANALYSIS_READ)
    public Map<String, Object> batch(@PathVariable("batch") String batch, @RequestParam(name = "material", required = false) String material) { return w4.batchStatus(batch, blank(material)); }

    @GetMapping("/mastchar/{code}/where-used")
    @RequirePermission(QmDocTypes.P_ANALYSIS_READ)
    public List<Map<String, Object>> whereUsed(@PathVariable("code") String code) { return w4.masterWhereUsed(code); }

    @GetMapping("/mastchar/{code}/line")
    @RequirePermission("qm.inspplan.read")
    public Map<String, Object> line(@PathVariable("code") String code) { return w4.lineFromMaster(code); }

    @PostMapping("/lots/{lot}/auto-decide")
    @RequirePermission(QmDocTypes.P_AUTO_DECIDE)
    public Map<String, Object> autoDecide(@PathVariable("lot") String lot) { return quality.autoDecide(lot, CurrentUser.require().username()); }

    public record BatchBody(String batch, String serial) {}

    @PostMapping("/lots/{lot}/batch")
    @RequirePermission("qm.insplot.update")
    public Doc setBatch(@PathVariable("lot") String lot, @RequestBody BatchBody body) { return quality.setLotBatch(lot, body == null ? null : blank(body.batch()), body == null ? null : blank(body.serial()), CurrentUser.require().username()); }

    @PostMapping("/lots/{lot}/batch-from-receipt")
    @RequirePermission(QmDocTypes.P_FLOW)
    public Doc batchFromReceipt(@PathVariable("lot") String lot) { return flows.batchFromReceipt(lot, CurrentUser.require()); }

    @PostMapping("/ncr/{ncr}/items-from-defects")
    @RequirePermission(QmDocTypes.P_NCRITEM_WORK)
    @ResponseStatus(HttpStatus.CREATED)
    public List<String> itemsFromDefects(@PathVariable("ncr") String ncr) { return flows.itemsFromDefects(ncr, CurrentUser.require()); }
}
