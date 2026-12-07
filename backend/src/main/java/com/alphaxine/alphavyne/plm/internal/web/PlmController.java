package com.alphaxine.alphavyne.plm.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocRequests;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.plm.api.PlmPermissions;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.service.BomExtractionFlows;
import com.alphaxine.alphavyne.plm.internal.service.DocumentControlService;
import com.alphaxine.alphavyne.plm.internal.service.AsBuiltService;
import com.alphaxine.alphavyne.plm.internal.service.PlmFlows;
import com.alphaxine.alphavyne.plm.internal.service.PlmTraceFlows;
import com.alphaxine.alphavyne.plm.internal.service.StandardPartService;
import com.alphaxine.alphavyne.plm.internal.service.PlmService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/plm")
public class PlmController {
    private final DocEngine engine;
    private final PlmFlows flows;
    private final PlmService service;
    private final DocumentControlService documents;
    private final StandardPartService stdParts;
    private final PlmTraceFlows trace;
    private final AsBuiltService asBuilt;
    private final BomExtractionFlows extraction;
    private final com.alphaxine.alphavyne.plm.internal.service.PlmDesignService design;

    public PlmController(com.alphaxine.alphavyne.plm.internal.service.PlmDesignService design, DocEngine engine, PlmFlows flows, PlmService service, DocumentControlService documents, StandardPartService stdParts, PlmTraceFlows trace, AsBuiltService asBuilt, BomExtractionFlows extraction) { this.design = design; this.extraction = extraction; this.trace = trace; this.asBuilt = asBuilt; this.engine = engine; this.flows = flows; this.service = service; this.documents = documents; this.stdParts = stdParts; }

    @GetMapping("/docs/{kind}")
    @RequirePermission(PlmPermissions.MODULE_ACCESS)
    public List<Doc> list(@PathVariable("kind") String kind, @RequestParam(name = "company", required = false) String company, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "q", required = false) String q) {
        return engine.list("plm", kind, RecordStore.Query.of(kind).company(company).status(status).text(q), CurrentUser.require());
    }

    @GetMapping("/docs/{kind}/{number}")
    @RequirePermission(PlmPermissions.MODULE_ACCESS)
    public Doc get(@PathVariable("kind") String kind, @PathVariable("number") String number) { return engine.get("plm", kind, number, CurrentUser.require()); }

    @PostMapping("/docs/{kind}")
    @RequirePermission(PlmPermissions.MODULE_ACCESS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("kind") String kind, @RequestBody DocRequests.Body body) { return engine.create("plm", kind, body.header(), body.lines(), CurrentUser.require()); }

    @PutMapping("/docs/{kind}/{number}")
    @RequirePermission(PlmPermissions.MODULE_ACCESS)
    public Doc update(@PathVariable("kind") String kind, @PathVariable("number") String number, @RequestBody DocRequests.Body body) {
        return engine.update("plm", kind, number, body.header(), body.lines(), body.version(), CurrentUser.require());
    }

    @PostMapping("/docs/{kind}/{number}/actions/{action}")
    @RequirePermission(PlmPermissions.MODULE_ACCESS)
    public Doc action(@PathVariable("kind") String kind, @PathVariable("number") String number, @PathVariable("action") String action, @RequestBody DocRequests.Action body) {
        return engine.transition("plm", kind, number, action, body.params(), CurrentUser.require());
    }

    @PostMapping("/changes/{number}/implement")
    @RequirePermission(PlmPermissions.FLOW)
    public Doc implement(@PathVariable("number") String number) { return flows.implement(number, CurrentUser.require()); }

    @GetMapping("/changes/{number}/impact")
    @RequirePermission(PlmPermissions.IMPACT_READ)
    public Map<String, Object> impact(@PathVariable("number") String number) { return flows.impact(number, CurrentUser.require()); }

    // ---- change requests, effectivity, baselines, variants (PLM-003, PLM-004) ----------------------------------------------------------------

    @PostMapping("/changereq/{number}/convert")
    @RequirePermission(PlmDocTypes.P_CR_CONVERT)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc convertRequest(@PathVariable("number") String number) { return design.convertRequest(number, CurrentUser.require()); }

    @GetMapping("/effectivity")
    @RequirePermission(PlmPermissions.EFFECTIVITY_READ)
    public Map<String, Object> effectivity(@RequestParam("material") String material, @RequestParam("plant") String plant, @RequestParam(name = "serial", required = false) String serial,
                                           @RequestParam(name = "lot", required = false) String lot, @RequestParam(name = "date", required = false) String date) {
        return design.bomFor(material, plant, serial == null || serial.isBlank() ? null : serial, lot == null || lot.isBlank() ? null : lot, date == null || date.isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(date));
    }

    @GetMapping("/baselines/{number}/compare")
    @RequirePermission(PlmPermissions.BASELINE_COMPARE)
    public Map<String, Object> compareBaseline(@PathVariable("number") String number, @RequestParam(name = "against", required = false) String against) { return design.compare(number, against, CurrentUser.require()); }

    @GetMapping("/families/{number}/options")
    @RequirePermission(PlmPermissions.VARIANT_CONFIGURE)
    public Map<String, Object> familyOptions(@PathVariable("number") String number) { return design.options(number, CurrentUser.require()); }

    public record ConfigureRequest(Map<String, String> selections, String date, String material, String version, String validFrom) {}

    @PostMapping("/families/{number}/resolve")
    @RequirePermission(PlmPermissions.VARIANT_CONFIGURE)
    public Map<String, Object> resolveFamily(@PathVariable("number") String number, @RequestBody ConfigureRequest r) {
        return design.resolve(number, r.selections(), r.date() == null || r.date().isBlank() ? java.time.LocalDate.now() : java.time.LocalDate.parse(r.date()), CurrentUser.require());
    }

    @PostMapping("/families/{number}/variant-bom")
    @RequirePermission(PlmPermissions.VARIANT_CONFIGURE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc variantBom(@PathVariable("number") String number, @RequestBody ConfigureRequest r) { return design.createVariantBom(number, r.selections(), r.material(), r.version(), r.validFrom(), CurrentUser.require()); }

    @GetMapping("/families/{number}/variants")
    @RequirePermission(PlmPermissions.VARIANT_CONFIGURE)
    public List<Map<String, Object>> variants(@PathVariable("number") String number) { engine.get("plm", PlmDocTypes.VARFAMILY, number, CurrentUser.require()); return design.variants(number); }

    @GetMapping("/where-used")
    @RequirePermission(PlmPermissions.WHERE_USED_READ)
    public List<Map<String, Object>> whereUsed(@RequestParam("component") String component) { return service.whereUsed(component); }

    // ---- controlled documents and the vault (PLM-010, PLM-001) ----------------------------------------------------------------------------

    @GetMapping("/documents/{number}/revisions/{rev}/content")
    @RequirePermission(PlmPermissions.DOC_READ)
    public Map<String, Object> content(@PathVariable("number") String number, @PathVariable("rev") String rev) {
        return documents.content(engine.get("plm", PlmDocTypes.DOCUMENT, number, CurrentUser.require()), rev);
    }

    /** How the browser viewer can show a revision (PLM-005); the content itself comes from the content endpoint. */
    @GetMapping("/documents/{number}/revisions/{rev}/view")
    @RequirePermission(PlmPermissions.DOC_READ)
    public Map<String, Object> view(@PathVariable("number") String number, @PathVariable("rev") String rev) {
        return documents.view(engine.get("plm", PlmDocTypes.DOCUMENT, number, CurrentUser.require()), rev);
    }

    public record ExtractRequest(String document, String rev, String material, String plant) {}

    /** Reads the product structure of a STEP, glTF or OBJ revision into a draft extraction document (PLM-009). */
    @PostMapping("/bomxtract/extract")
    @RequirePermission(PlmPermissions.BOMXTRACT_EXTRACT)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc extract(@RequestBody ExtractRequest r) { return extraction.extract(r.document(), r.rev(), r.material(), r.plant(), CurrentUser.require()); }

    @PostMapping("/bomxtract/{number}/create-bom")
    @RequirePermission(PlmDocTypes.P_BX_CONFIRM)
    public Doc createBom(@PathVariable("number") String number) { return extraction.createBom(number, CurrentUser.require()); }

    @GetMapping("/documents/{number}/verify")
    @RequirePermission(PlmPermissions.DOC_READ)
    public Map<String, Object> verify(@PathVariable("number") String number) {
        return documents.verify(engine.get("plm", PlmDocTypes.DOCUMENT, number, CurrentUser.require()));
    }

    @GetMapping("/documents/{number}/compare")
    @RequirePermission(PlmPermissions.DOC_READ)
    public Map<String, Object> compare(@PathVariable("number") String number, @RequestParam("from") String from, @RequestParam("to") String to) {
        return documents.compare(engine.get("plm", PlmDocTypes.DOCUMENT, number, CurrentUser.require()), from, to);
    }

    @GetMapping("/vault/formats")
    @RequirePermission(PlmPermissions.DOC_READ)
    public Map<String, Object> formats() { return documents.formats(); }

    // ---- EBOM to MBOM (PLM-002) and standard parts (PLM-008) ---------------------------------------------------------------------------------

    @PostMapping("/mbom/{number}/publish")
    @RequirePermission(PlmDocTypes.P_MX_PUBLISH)
    public Doc publishMbom(@PathVariable("number") String number) { return flows.publishMbom(number, CurrentUser.require()); }

    @GetMapping("/stdparts/{number}/usage")
    @RequirePermission(PlmPermissions.STDPART_READ)
    public Map<String, Object> stdPartUsage(@PathVariable("number") String number) {
        return stdParts.usage(engine.get("plm", PlmDocTypes.STDPART, number, CurrentUser.require()));
    }

    // ---- requirements traceability (PLM-006), as-built and digital product record (PLM-007) --------------------------------------------------

    @GetMapping("/traceability")
    @RequirePermission(PlmPermissions.REQUIREMENT_READ)
    public Map<String, Object> traceability(@RequestParam(name = "source", required = false) String source, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "material", required = false) String material) {
        return trace.matrix(source, status, material, CurrentUser.require());
    }

    @PostMapping("/asbuilt/from-order")
    @RequirePermission(PlmDocTypes.P_AB_CAPTURE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc asBuiltFromOrder(@RequestBody Map<String, Object> body) {
        return trace.captureFromOrder(str(body, "order"), str(body, "serial"), str(body, "batch"), body.get("qty"), CurrentUser.require());
    }

    @GetMapping("/asbuilt/{number}/verify")
    @RequirePermission(PlmPermissions.ASBUILT_READ)
    public Map<String, Object> asBuiltVerify(@PathVariable("number") String number) { return asBuilt.verify(engine.get("plm", PlmDocTypes.ASBUILT, number, CurrentUser.require())); }

    @GetMapping("/product-record")
    @RequirePermission(PlmPermissions.ASBUILT_READ)
    public Map<String, Object> productRecord(@RequestParam("material") String material, @RequestParam(name = "serial", required = false) String serial, @RequestParam(name = "batch", required = false) String batch) {
        return trace.productRecord(material, serial, batch, CurrentUser.require());
    }

    private static String str(Map<String, Object> m, String k) { Object v = m.get(k); return v == null || String.valueOf(v).isBlank() ? null : String.valueOf(v); }
}
