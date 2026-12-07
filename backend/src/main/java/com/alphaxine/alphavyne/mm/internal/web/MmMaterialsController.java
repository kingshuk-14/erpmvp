package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.CatalogueFlows;
import com.alphaxine.alphavyne.mm.internal.service.ClassificationService;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Material classification search, e-catalogues, cart and punch-out (MM-001, MM-010). */
@RestController
@RequestMapping("/api/mm")
public class MmMaterialsController {
    public record PunchOutStart(String setup, String companyCode, String plant) {}
    public record PunchOutReturn(String payload) {}
    public record SubIssue(List<Map<String, Object>> lines) {}
    public record SubReturn(String material, Object qty, String storageLocation) {}
    public record SubReceive(Object qty, String storageLocation, Map<String, Object> consumed) {}
    public record SubClose(boolean writeOff) {}

    private final ClassificationService classification;
    private final CatalogueFlows catalogue;
    private final com.alphaxine.alphavyne.mm.internal.service.VendorEvaluationService vendorEval;
    private final com.alphaxine.alphavyne.mm.internal.service.VendorSourcingFlows sourcing;
    private final com.alphaxine.alphavyne.mm.internal.service.SubcontractService subcon;
    private final com.alphaxine.alphavyne.mm.internal.service.TradeService trade;
    private final com.alphaxine.alphavyne.mm.internal.service.ForecastService forecast;
    private final com.alphaxine.alphavyne.mm.internal.service.SupplierRiskService risk;

    public MmMaterialsController(ClassificationService classification, CatalogueFlows catalogue, com.alphaxine.alphavyne.mm.internal.service.VendorEvaluationService vendorEval, com.alphaxine.alphavyne.mm.internal.service.VendorSourcingFlows sourcing, com.alphaxine.alphavyne.mm.internal.service.SubcontractService subcon,
            com.alphaxine.alphavyne.mm.internal.service.TradeService trade, com.alphaxine.alphavyne.mm.internal.service.ForecastService forecast, com.alphaxine.alphavyne.mm.internal.service.SupplierRiskService risk) {
        this.subcon = subcon; this.trade = trade; this.forecast = forecast; this.risk = risk;
        this.classification = classification; this.catalogue = catalogue; this.vendorEval = vendorEval; this.sourcing = sourcing;
    }

    @GetMapping("/classification/search")
    @RequirePermission(MmMaterialsDocTypes.P_CLASS_READ)
    public List<Map<String, Object>> search(@RequestParam(name = "scheme", required = false) String scheme, @RequestParam(name = "class", required = false) String cls,
                                            @RequestParam(name = "characteristic", required = false) String characteristic, @RequestParam(name = "op", required = false) String op,
                                            @RequestParam(name = "value", required = false) String value, @RequestParam(name = "text", required = false) String text) {
        return classification.search(new ClassificationService.Search(scheme, cls, characteristic, op, value, text));
    }

    @GetMapping("/classification/classes/{code}/characteristics")
    @RequirePermission(MmMaterialsDocTypes.P_CLASS_READ)
    public List<Map<String, Object>> characteristics(@PathVariable("code") String code) { return classification.characteristics(code); }

    @PostMapping("/catalogue/import")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission("mm.catalog.create")
    public Map<String, Object> importCatalogue(@RequestBody CatalogueFlows.Import in) { return catalogue.importCsv(in, CurrentUser.require()); }

    @GetMapping("/catalogue/search")
    @RequirePermission("mm.catalog.read")
    public List<Map<String, Object>> searchCatalogue(@RequestParam(name = "q", required = false) String q, @RequestParam(name = "vendor", required = false) String vendor) {
        return catalogue.search(q, vendor, CurrentUser.require());
    }

    @PostMapping("/catalogue/cart/requisition")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmMaterialsDocTypes.P_CART)
    public Doc cart(@RequestBody CatalogueFlows.Cart cart) { return catalogue.cartToRequisition(cart, CurrentUser.require()); }

    @PostMapping("/punchout/start")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission("mm.punchout.create")
    public Map<String, Object> start(@RequestBody PunchOutStart r) { return catalogue.punchOutStart(r.setup(), r.companyCode(), r.plant(), CurrentUser.require()); }

    @PostMapping("/punchout/{number}/return")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmMaterialsDocTypes.P_PUNCHOUT_RETURN)
    public Doc ret(@PathVariable("number") String number, @RequestBody PunchOutReturn r) { return catalogue.punchOutReturn(number, r.payload(), CurrentUser.require()); }

    @GetMapping("/vendors/ranking")
    @RequirePermission(MmMaterialsDocTypes.P_VENDOR_READ)
    public List<Map<String, Object>> ranking() { return vendorEval.ranking(); }

    @GetMapping("/vendors/{vendor}/evaluation")
    @RequirePermission(MmMaterialsDocTypes.P_VENDOR_READ)
    public Map<String, Object> evaluation(@PathVariable("vendor") String vendor) { return vendorEval.evaluation(vendor); }

    @PostMapping("/requisitions/source")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmMaterialsDocTypes.P_VENDOR_SOURCE)
    public Map<String, Object> source(@RequestBody com.alphaxine.alphavyne.mm.internal.service.VendorSourcingFlows.Request r) { return sourcing.sourceRequisition(r, CurrentUser.require()); }

    @PostMapping("/subcontract/{number}/release")
    @RequirePermission(MmMaterialsDocTypes.P_SUBCON_RELEASE)
    public Doc subRelease(@PathVariable("number") String n) { return subcon.release(n, CurrentUser.require()); }

    @PostMapping("/subcontract/{number}/issue")
    @RequirePermission(MmMaterialsDocTypes.P_SUBCON_ISSUE)
    public Doc subIssue(@PathVariable("number") String n, @RequestBody SubIssue r) { return subcon.issue(n, r.lines(), CurrentUser.require()); }

    @PostMapping("/subcontract/{number}/return")
    @RequirePermission(MmMaterialsDocTypes.P_SUBCON_ISSUE)
    public Doc subReturn(@PathVariable("number") String n, @RequestBody SubReturn r) { return subcon.returnComponents(n, r.material(), r.qty(), r.storageLocation(), CurrentUser.require()); }

    @PostMapping("/subcontract/{number}/receive")
    @RequirePermission(MmMaterialsDocTypes.P_SUBCON_RECEIVE)
    public Doc subReceive(@PathVariable("number") String n, @RequestBody SubReceive r) { return subcon.receive(n, r.qty(), r.storageLocation(), r.consumed(), CurrentUser.require()); }

    @PostMapping("/subcontract/{number}/close")
    @RequirePermission(MmMaterialsDocTypes.P_SUBCON_CLOSE)
    public Doc subClose(@PathVariable("number") String n, @RequestBody SubClose r) { return subcon.close(n, r.writeOff(), CurrentUser.require()); }

    @GetMapping("/subcontract/stock-at-vendor")
    @RequirePermission("mm.subcon.read")
    public List<Map<String, Object>> atVendor(@RequestParam(name = "vendor", required = false) String vendor) { return subcon.stockAtVendor(vendor, CurrentUser.require()); }

    @GetMapping("/subcontract/{number}/reconciliation")
    @RequirePermission("mm.subcon.read")
    public List<Map<String, Object>> reconciliation(@PathVariable("number") String n) { return subcon.reconciliation(n, CurrentUser.require()); }

    @GetMapping("/trade/shipments/{number}/checks")
    @RequirePermission("mm.impship.read")
    public List<Map<String, Object>> checks(@PathVariable("number") String n) { CurrentUser.require(); return trade.checks(n); }

    @GetMapping("/trade/shipments/{number}/landed-cost")
    @RequirePermission("mm.impship.read")
    public Map<String, Object> landed(@PathVariable("number") String n) { return trade.landedCost(n); }

    @GetMapping("/forecast")
    @RequirePermission(MmMaterialsDocTypes.P_FORECAST)
    public Map<String, Object> forecast(@RequestParam(name = "material") String material, @RequestParam(name = "plant") String plant, @RequestParam(name = "method", required = false) String method,
                                        @RequestParam(name = "horizon", required = false, defaultValue = "6") int horizon) {
        if (!CurrentUser.require().canAccess(com.alphaxine.alphavyne.platform.security.Principal.SCOPE_PLANT, plant)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden("You have no access to plant " + plant + ".");
        return forecast.forecast(material, plant, method, horizon);
    }

    @GetMapping("/supplier-risk")
    @RequirePermission(MmMaterialsDocTypes.P_SUPRISK)
    public List<Map<String, Object>> supplierRisk() { return risk.overview(); }

    @GetMapping("/supplier-risk/{vendor}")
    @RequirePermission(MmMaterialsDocTypes.P_SUPRISK)
    public Map<String, Object> supplierRisk(@PathVariable("vendor") String vendor) { return risk.score(vendor); }
}
