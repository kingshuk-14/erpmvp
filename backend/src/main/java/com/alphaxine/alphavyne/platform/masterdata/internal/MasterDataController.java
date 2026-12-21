package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataPermissions;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Currency;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Material;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Uom;
import java.util.List;
import java.util.TreeSet;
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
@RequestMapping("/api/masterdata")
public class MasterDataController {
    public record PartnerView(String number, String kind, String name, String taxId, String country, String email,
                              String phone, String city, String address, boolean active, List<String> roles, int version) {
        static PartnerView of(BusinessPartner p) {
            return new PartnerView(p.number(), p.kind(), p.name(), p.taxId(), p.country(), p.email(), p.phone(), p.city(),
                    p.address(), p.active(), new TreeSet<>(p.roles()).stream().toList(), p.version());
        }
    }

    public record MaterialView(String number, String description, String materialType, String baseUom, boolean active, int version) {
        static MaterialView of(Material m) {
            return new MaterialView(m.number(), m.description(), m.materialType(), m.baseUom(), m.active(), m.version());
        }
    }

    public record CurrencyRequest(String code, String name, Integer minorUnits) {}

    public record UomRequest(String code, String name, String dimension) {}

    @GetMapping("/exchange-rates")
    @RequirePermission(MasterDataPermissions.EXCHANGE_RATE_READ)
    public List<MasterDataModel.ExchangeRate> rates(@RequestParam(name = "from", required = false) String from,
                                                    @RequestParam(name = "to", required = false) String to,
                                                    @RequestParam(name = "type", required = false) String type,
                                                    @RequestParam(name = "limit", required = false) Integer limit) {
        return service.rates(from, to, type, limit);
    }

    @PostMapping("/exchange-rates")
    @RequirePermission(MasterDataPermissions.EXCHANGE_RATE_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public MasterDataModel.ExchangeRate createRate(@RequestBody MasterDataService.RateRequest r) {
        return service.createRate(r, CurrentUser.username());
    }

    private final PartnerGovernanceService governance;

    private final MasterDataService service;
    private final ImportService imports;

    public MasterDataController(MasterDataService service, ImportService imports, PartnerGovernanceService governance) {
        this.service = service;
        this.imports = imports;
        this.governance = governance;
    }

    @GetMapping("/currencies")
    @RequirePermission(MasterDataPermissions.CURRENCY_READ)
    public List<Currency> currencies() { return service.currencies(); }

    @PostMapping("/currencies")
    @RequirePermission(MasterDataPermissions.CURRENCY_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Currency createCurrency(@RequestBody CurrencyRequest r) {
        return service.createCurrency(r.code(), r.name(), r.minorUnits(), CurrentUser.username());
    }

    @GetMapping("/uoms")
    @RequirePermission(MasterDataPermissions.UOM_READ)
    public List<Uom> uoms() { return service.uoms(); }

    @PostMapping("/uoms")
    @RequirePermission(MasterDataPermissions.UOM_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Uom createUom(@RequestBody UomRequest r) { return service.createUom(r.code(), r.name(), r.dimension(), CurrentUser.username()); }

    @GetMapping("/business-partners")
    @RequirePermission(MasterDataPermissions.BP_READ)
    public List<PartnerView> partners(@RequestParam(name = "q", required = false) String q,
                                      @RequestParam(name = "role", required = false) String role,
                                      @RequestParam(name = "limit", required = false) Integer limit) {
        return service.partners(q, role, limit).stream().map(PartnerView::of).toList();
    }

    @GetMapping("/business-partners/{number}")
    @RequirePermission(MasterDataPermissions.BP_READ)
    public PartnerView partner(@PathVariable("number") String number) { return PartnerView.of(service.partner(number)); }

    @GetMapping("/business-partners/{number}/tax-id-check")
    @RequirePermission(MasterDataPermissions.BP_READ)
    public MasterDataService.TaxIdStatus taxIdStatus(@PathVariable("number") String number) { return service.partnerTaxIdStatus(number); }

    @GetMapping("/tax-id-check")
    @RequirePermission(MasterDataPermissions.BP_READ)
    public MasterDataService.TaxIdStatus taxIdCheck(@RequestParam("value") String value, @RequestParam(name = "country", required = false) String country) { return service.checkTaxId(value, country); }

    @PostMapping("/business-partners")
    @RequirePermission(MasterDataPermissions.BP_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public PartnerView createPartner(@RequestBody MasterDataService.PartnerRequest r) {
        return PartnerView.of(service.createPartner(r, CurrentUser.username()));
    }

    @PutMapping("/business-partners/{number}")
    @RequirePermission(MasterDataPermissions.BP_UPDATE)
    public PartnerView updatePartner(@PathVariable("number") String number, @RequestBody MasterDataService.PartnerRequest r) {
        if (governance != null) governance.assertDirectChangeAllowed();
        return PartnerView.of(service.updatePartner(number, r, CurrentUser.username()));
    }

    public record DecisionRequest(Boolean approve, String comment) {}

    @GetMapping("/business-partners/duplicates")
    @RequirePermission(MasterDataPermissions.CHANGE_READ)
    public List<PartnerGovernanceService.Candidate> duplicates(@RequestParam(name = "name", required = false) String name, @RequestParam(name = "taxId", required = false) String taxId,
                                                               @RequestParam(name = "country", required = false) String country, @RequestParam(name = "except", required = false) String except) {
        return governance.duplicates(name, taxId, country, except);
    }

    @PostMapping("/business-partners/{number}/change-requests")
    @RequirePermission(MasterDataPermissions.BP_UPDATE)
    @ResponseStatus(HttpStatus.CREATED)
    public PartnerGovernanceService.ChangeView requestChange(@PathVariable("number") String number, @RequestBody MasterDataService.PartnerRequest r) { return governance.request(number, r, CurrentUser.username()); }

    @GetMapping("/change-requests")
    @RequirePermission(MasterDataPermissions.CHANGE_READ)
    public List<PartnerGovernanceService.ChangeView> changeRequests(@RequestParam(name = "status", required = false) String status) { return governance.changes(status); }

    @PostMapping("/change-requests/{id}/decide")
    @RequirePermission(MasterDataPermissions.CHANGE_APPROVE)
    public PartnerGovernanceService.ChangeView decide(@PathVariable("id") long id, @RequestBody DecisionRequest r) { return governance.decide(id, Boolean.TRUE.equals(r.approve()), r.comment(), CurrentUser.username()); }

    @GetMapping("/materials")
    @RequirePermission(MasterDataPermissions.MATERIAL_READ)
    public List<MaterialView> materials(@RequestParam(name = "q", required = false) String q,
                                        @RequestParam(name = "limit", required = false) Integer limit) {
        return service.materials(q, limit).stream().map(MaterialView::of).toList();
    }

    @PostMapping("/materials")
    @RequirePermission(MasterDataPermissions.MATERIAL_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public MaterialView createMaterial(@RequestBody MasterDataService.MaterialRequest r) {
        return MaterialView.of(service.createMaterial(r, CurrentUser.username()));
    }

    @PutMapping("/materials/{number}")
    @RequirePermission(MasterDataPermissions.MATERIAL_UPDATE)
    public MaterialView updateMaterial(@PathVariable("number") String number, @RequestBody MasterDataService.MaterialRequest r) {
        return MaterialView.of(service.updateMaterial(number, r, CurrentUser.username()));
    }

    public record ImportBody(String entity, String csv, Boolean dryRun) {}

    /** CSV import. Dry run (default) validates and writes nothing; a real run is all-or-nothing. */
    @PostMapping("/import")
    @RequirePermission(MasterDataPermissions.IMPORT_RUN)
    public ImportService.Report importCsv(@RequestBody ImportBody body) {
        return imports.run(body.entity(), body.csv(), body.dryRun() == null || body.dryRun(), CurrentUser.username());
    }
}
