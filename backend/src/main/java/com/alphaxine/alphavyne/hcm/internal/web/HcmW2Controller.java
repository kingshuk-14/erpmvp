package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmB1Permissions;
import com.alphaxine.alphavyne.hcm.api.HcmW2Permissions;
import com.alphaxine.alphavyne.hcm.internal.service.HcmW2Service;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HCM gap wave 2: compa-ratio, rate lookup, candidate duplicates, data subject export and erasure, access log, offer link. */
@RestController
@RequestMapping("/api/hcm/w2")
public class HcmW2Controller {
    private final HcmW2Service service;

    public HcmW2Controller(HcmW2Service service) { this.service = service; }

    @GetMapping("/comparatio")
    @RequirePermission(HcmB1Permissions.COMPA_READ)
    public Map<String, Object> compa(@RequestParam(name = "grade", required = false) String grade) { return service.compaRatio(grade, CurrentUser.require()); }

    @GetMapping("/rates/perdiem")
    @RequirePermission(HcmB1Permissions.RATE_LOOKUP)
    public Map<String, Object> perDiem(@RequestParam("locationClass") String locationClass, @RequestParam(name = "grade", required = false) String grade, @RequestParam(name = "date", required = false) String date, @RequestParam("days") long days) {
        return service.perDiem(locationClass, grade, date, days);
    }

    @GetMapping("/rates/mileage")
    @RequirePermission(HcmB1Permissions.RATE_LOOKUP)
    public Map<String, Object> mileage(@RequestParam("vehicleType") String vehicleType, @RequestParam(name = "date", required = false) String date, @RequestParam("km") long km) { return service.mileage(vehicleType, date, km); }

    @GetMapping("/candidates/duplicates")
    @RequirePermission(HcmB1Permissions.DUPLICATES_READ)
    public List<Map<String, Object>> duplicates() { return service.duplicates(); }

    @GetMapping("/dsar/{employee}/export")
    @RequirePermission(HcmB1Permissions.DSAR_EXPORT)
    public Map<String, Object> export(@PathVariable("employee") String employee) { return service.export(employee, CurrentUser.require()); }

    public record EraseBody(String dsar) {}

    @PostMapping("/dsar/{employee}/erase")
    @RequirePermission(HcmB1Permissions.DSAR_ERASE)
    public Map<String, Object> erase(@PathVariable("employee") String employee, @RequestBody EraseBody b) { return service.erase(employee, b.dsar(), CurrentUser.require()); }

    @GetMapping("/accesslog")
    @RequirePermission(HcmB1Permissions.ACCESS_LOG_READ)
    public List<Map<String, Object>> accessLog(@RequestParam(name = "actor", required = false) String actor) { return service.accessLog(actor); }

    @PostMapping("/bank/encrypt-existing")
    @RequirePermission(HcmW2Permissions.BANK_ENCRYPT)
    public Map<String, Object> encryptBank() { return service.migrateBankEncryption(CurrentUser.require()); }

    @PostMapping("/offers/{offer}/link")
    @RequirePermission(HcmW2Permissions.OFFER_LINK)
    public Map<String, Object> offerLink(@PathVariable("offer") String offer) { return service.offerLink(offer, CurrentUser.require()); }
}
