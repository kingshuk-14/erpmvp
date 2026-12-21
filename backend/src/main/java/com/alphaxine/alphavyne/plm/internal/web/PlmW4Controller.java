package com.alphaxine.alphavyne.plm.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Flows;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Reports;
import com.alphaxine.alphavyne.plm.internal.service.PlmW4Service;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave W4 reads, printouts and BOM tools of Product Lifecycle. */
@RestController
@RequestMapping("/api/plm/w4")
public class PlmW4Controller {
    private final PlmW4Reports reports;
    private final PlmW4Flows flows;
    private final PlmW4Service service;

    public PlmW4Controller(PlmW4Reports reports, PlmW4Flows flows, PlmW4Service service) { this.reports = reports; this.flows = flows; this.service = service; }

    private static LocalDate date(String s) {
        try { return s == null || s.isBlank() ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    private static long milli(String s) {
        try { return new java.math.BigDecimal(s).movePointRight(3).longValueExact(); } catch (RuntimeException e) { throw new PlatformException.Invalid("Give the quantity as a number with at most three decimals."); }
    }

    @GetMapping("/explosion")
    @RequirePermission(PlmW4.P_REPORT)
    public Map<String, Object> explosion(@RequestParam("material") String material, @RequestParam("plant") String plant, @RequestParam(name = "qty", defaultValue = "1") String qty, @RequestParam(name = "on", required = false) String on,
            @RequestParam(name = "multiLevel", defaultValue = "true") boolean multi) { return reports.explode(material, plant, date(on), milli(qty), multi); }

    @GetMapping("/where-used")
    @RequirePermission(PlmW4.P_REPORT)
    public List<Map<String, Object>> whereUsed(@RequestParam("component") String component) { return reports.whereUsedMulti(component); }

    @GetMapping("/compare")
    @RequirePermission(PlmW4.P_REPORT)
    public Map<String, Object> compare(@RequestParam("a") String a, @RequestParam("b") String b) { return reports.compare(a, b); }

    @GetMapping("/lead-time")
    @RequirePermission(PlmW4.P_REPORT)
    public Map<String, Object> leadTime(@RequestParam("routing") String routing, @RequestParam(name = "qty", defaultValue = "1") String qty) { return reports.leadTime(routing, milli(qty)); }

    @GetMapping("/documents")
    @RequirePermission(PlmW4.P_REPORT)
    public List<Map<String, Object>> documents(@RequestParam(name = "classCode", required = false) String classCode, @RequestParam(name = "characteristic", required = false) String characteristic, @RequestParam(name = "value", required = false) String value) {
        com.alphaxine.alphavyne.platform.security.Principal me = CurrentUser.require();
        return reports.searchDocuments(blank(classCode), blank(characteristic), blank(value), d -> service.documentVisible(d, me));
    }

    @GetMapping("/doc-links")
    @RequirePermission(PlmW4.P_REPORT)
    public List<Map<String, Object>> links(@RequestParam(name = "objectType", required = false) String type, @RequestParam(name = "objectKey", required = false) String key, @RequestParam(name = "document", required = false) String document) {
        return reports.links(blank(type), blank(key), blank(document));
    }

    @GetMapping("/print")
    @RequirePermission(PlmW4.P_PRINT)
    public Map<String, Object> print(@RequestParam("kind") String kind, @RequestParam("number") String number) {
        return Map.of("filename", number + ".pdf", "contentType", "application/pdf", "base64", java.util.Base64.getEncoder().encodeToString(reports.print(kind, number)));
    }

    public record CopyRequest(String bom, String material, String plant, String version, String validFrom, String alternative, String note) {}

    @PostMapping("/bom-copy")
    @RequirePermission(PlmW4.P_BOM_COPY)
    public Map<String, Object> copy(@RequestBody CopyRequest r) {
        Map<String, Object> o = new java.util.LinkedHashMap<>();
        o.put("material", r.material()); o.put("plant", r.plant()); o.put("version", r.version()); o.put("validFrom", r.validFrom()); o.put("alternative", r.alternative()); o.put("note", r.note());
        com.alphaxine.alphavyne.platform.common.records.Doc d = flows.copy(r.bom(), o, CurrentUser.require());
        return Map.of("number", d.number(), "status", d.status());
    }

    public record MassReplaceRequest(List<String> boms, String from, String to, String version, String validFrom) {}

    @PostMapping("/bom-mass-replace")
    @RequirePermission(PlmW4.P_BOM_MASS)
    public Map<String, Object> massReplace(@RequestBody MassReplaceRequest r) { return flows.massReplace(r.boms(), r.from(), r.to(), r.version(), r.validFrom(), CurrentUser.require()); }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }
}
