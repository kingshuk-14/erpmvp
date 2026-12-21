package com.alphaxine.alphavyne.qm.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.qm.api.QmPermissions;
import com.alphaxine.alphavyne.qm.internal.service.AuditExportService;
import com.alphaxine.alphavyne.qm.internal.service.CalibrationService;
import com.alphaxine.alphavyne.qm.internal.service.CertificateService;
import com.alphaxine.alphavyne.qm.internal.service.QmFlows;
import com.alphaxine.alphavyne.qm.internal.service.SpcService;
import com.alphaxine.alphavyne.qm.internal.service.SupplierQualityService;
import java.time.LocalDate;
import com.alphaxine.alphavyne.qm.internal.service.QualityService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/qm")
public class QmController {
    private final DocEngine engine;
    private final QualityService quality;
    private final QmFlows flows;
    private final CertificateService certificates;
    private final SpcService spc;
    private final SupplierQualityService suppliers;
    private final AuditExportService auditExport;
    private final CalibrationService calibration;
    private final com.alphaxine.alphavyne.qm.internal.service.WarrantyService warranty;
    private final com.alphaxine.alphavyne.qm.internal.service.VisionService vision;
    private final com.alphaxine.alphavyne.qm.internal.service.CapaService capa;
    private final com.alphaxine.alphavyne.qm.internal.service.QmExtFlows ext;
    private final com.alphaxine.alphavyne.qm.internal.service.QualityDashboardService dashboard;
    private final com.alphaxine.alphavyne.qm.internal.service.WarrantyAnalysisService warrantyAnalysis;

    public QmController(DocEngine engine, QualityService quality, QmFlows flows, CertificateService certificates, SpcService spc, SupplierQualityService suppliers, AuditExportService auditExport, CalibrationService calibration,
            com.alphaxine.alphavyne.qm.internal.service.WarrantyService warranty, com.alphaxine.alphavyne.qm.internal.service.VisionService vision, com.alphaxine.alphavyne.qm.internal.service.CapaService capa,
            com.alphaxine.alphavyne.qm.internal.service.QmExtFlows ext, com.alphaxine.alphavyne.qm.internal.service.QualityDashboardService dashboard, com.alphaxine.alphavyne.qm.internal.service.WarrantyAnalysisService warrantyAnalysis) {
        this.ext = ext; this.dashboard = dashboard; this.warrantyAnalysis = warrantyAnalysis;
        this.capa = capa;
        this.warranty = warranty; this.vision = vision; this.calibration = calibration; this.engine = engine; this.quality = quality; this.flows = flows; this.certificates = certificates; this.spc = spc; this.suppliers = suppliers; this.auditExport = auditExport;
    }

    @GetMapping("/docs/{kind}")
    @RequirePermission(QmPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("qm", kind, RecordStore.Query.of(kind).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(QmPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("qm", kind, number, CurrentUser.require()); }

    @PostMapping("/docs/{kind}")
    @RequirePermission(QmPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("qm", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(QmPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("qm", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(QmPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("qm", kind, number, action, body.params(), CurrentUser.require());
    }

    /** Open an inspection lot for a goods receipt (MM) as the signed-in user. */
    @PostMapping("/flows/lot-from-receipt/{receipt}")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_FLOW)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc lotFromReceipt(@PathVariable("receipt") String receipt) { return flows.lotFromReceipt(receipt, CurrentUser.require()); }

    @PostMapping("/flows/ncr-from-lot/{lot}")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_FLOW)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc ncrFromLot(@PathVariable("lot") String lot) { return flows.ncrFromLot(lot, CurrentUser.require()); }

    @GetMapping("/summary")
    @RequirePermission(QmPermissions.SUMMARY_READ)
    public Map<String, Object> summary() { return quality.summary(); }

    /** Verifies a certificate: seal recomputed, lot unchanged, not revoked; optionally against the seal printed on a copy. */
    @GetMapping("/certificates/{number}/verify")
    @RequirePermission(QmPermissions.CERT_VERIFY)
    public Map<String, Object> verifyCertificate(@PathVariable("number") String number, @RequestParam(name = "seal", required = false) String seal) { return certificates.verify(number, seal); }

    @GetMapping("/certificates/{number}/print")
    @RequirePermission("qm.cert.read")
    public Map<String, Object> printCertificate(@PathVariable("number") String number) { return certificates.print(number); }

    @GetMapping("/spc")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_SPC_READ)
    public List<Map<String, Object>> spcOverview() { return spc.overview(); }

    @GetMapping("/spc/{parameter}/chart")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_SPC_READ)
    public Map<String, Object> spcChart(@PathVariable("parameter") String parameter) { return spc.chart(parameter); }

    @GetMapping("/supplier-quality")
    @RequirePermission(QmPermissions.SUPPLIER_READ)
    public List<SupplierQualityService.Row> supplierQuality(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return suppliers.scorecards(from == null || from.isBlank() ? null : LocalDate.parse(from), to == null || to.isBlank() ? null : LocalDate.parse(to));
    }

    @GetMapping("/audit-export/{profile}")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_AUDIT_EXPORT)
    public Map<String, Object> auditExport(@PathVariable("profile") String profile, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return auditExport.export(profile, from == null || from.isBlank() ? null : LocalDate.parse(from), to == null || to.isBlank() ? null : LocalDate.parse(to), CurrentUser.require().username());
    }

    @GetMapping("/calibration/schedule")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_CAL_READ)
    public List<com.alphaxine.alphavyne.qm.api.InstrumentRegister.Instrument> calibrationSchedule() { return calibration.schedule(); }

    @GetMapping("/calibration/usage/{equipment}")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_CAL_READ)
    public List<Map<String, Object>> calibrationUsage(@PathVariable("equipment") String equipment) { return calibration.usage(equipment); }

    @GetMapping("/warranty/clusters")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_WARRANTY_ANALYSE)
    public Map<String, Object> warrantyClusters(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) { return warranty.clusters(material, from, to); }

    @GetMapping("/warranty/{claim}/root-cause-suggestion")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_WARRANTY_ANALYSE)
    public Map<String, Object> rootCauseSuggestion(@PathVariable("claim") String claim) { return warranty.suggestRootCause(claim); }

    @GetMapping("/vision/summary")
    @RequirePermission("qm.visionresult.read")
    public Map<String, Object> visionSummary(@RequestParam(name = "line", required = false) String line) { return vision.summary(line); }

    @GetMapping("/vision/by-order/{order}")
    @RequirePermission("qm.visionresult.read")
    public List<Doc> visionByOrder(@PathVariable("order") String order) { return vision.resultsForOrder(order); }

    @GetMapping("/capa/due")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_CAPA_READ)
    public List<Map<String, Object>> capaDue(@RequestParam(name = "asOf", required = false) String asOf) { return capa.due(asOf == null || asOf.isBlank() ? null : LocalDate.parse(asOf)); }

    @PostMapping("/capa/remind")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_NCR_WORK)
    public Map<String, Object> capaRemind() { return capa.remind(null, CurrentUser.require().username()); }

    public record SupplierNotice(String message) {}

    @PostMapping("/ncr/{number}/notify-supplier")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_NCR_WORK)
    public Doc notifySupplier(@PathVariable("number") String number, @RequestBody SupplierNotice body) {
        engine.get("qm", com.alphaxine.alphavyne.qm.api.QmDocTypes.NCR, number, CurrentUser.require());
        return capa.notifySupplier(number, body == null ? null : body.message(), CurrentUser.require().username());
    }

    public record ResultsBody(List<com.alphaxine.alphavyne.qm.internal.service.QmExtFlows.Result> results) {}

    /** The inspector's sheet: all results of a lot in one transaction (each one is an ordinary record action, so every rule of the lot still applies). */
    @PostMapping("/flows/lot/{lot}/results")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_LOT_RECORD)
    public Doc recordResults(@PathVariable("lot") String lot, @RequestBody ResultsBody body) { return ext.recordResults(lot, body == null ? null : body.results(), CurrentUser.require()); }

    /** A draft supplier claim from a non-conformance report (type, reason, optional quantity and amount in the body). Moves no stock and posts nothing. */
    @PostMapping("/flows/claim-from-ncr/{ncr}")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_FLOW)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc claimFromNcr(@PathVariable("ncr") String ncr, @RequestBody Map<String, Object> body) { return ext.claimFromNcr(ncr, body == null ? Map.of() : body, CurrentUser.require()); }

    @GetMapping("/dashboard")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_DASHBOARD_READ)
    public Map<String, Object> dashboard(@RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) {
        return dashboard.dashboard(from == null || from.isBlank() ? null : LocalDate.parse(from), to == null || to.isBlank() ? null : LocalDate.parse(to));
    }

    @GetMapping("/worklist")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_WORKLIST_READ)
    public Map<String, Object> worklist() { return dashboard.worklist(); }

    /** The certificate as a PDF (base64 in JSON, like the other print endpoints). */
    @GetMapping("/certificates/{number}/pdf")
    @RequirePermission("qm.cert.read")
    public Map<String, Object> certificatePdf(@PathVariable("number") String number) {
        return com.alphaxine.alphavyne.platform.common.records.Data.mapOf("certificate", number, "filename", "certificate-" + number + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(certificates.pdf(number)));
    }

    @GetMapping("/warranty/analysis")
    @RequirePermission(com.alphaxine.alphavyne.qm.api.QmDocTypes.P_WARRANTY_ANALYSE)
    public Map<String, Object> warrantyAnalysis(@RequestParam(name = "material", required = false) String material, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to) { return warrantyAnalysis.analysis(material, from, to); }
}
