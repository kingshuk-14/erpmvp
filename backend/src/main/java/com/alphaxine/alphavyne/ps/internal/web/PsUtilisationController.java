package com.alphaxine.alphavyne.ps.internal.web;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.ps.api.PsA1;
import com.alphaxine.alphavyne.ps.internal.service.UtilisationService;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Wave A1 Project System endpoints (read-only analyses). */
@RestController
@RequestMapping("/api/ps/a1")
public class PsUtilisationController {
    private final UtilisationService utilisation;

    public PsUtilisationController(UtilisationService utilisation) { this.utilisation = utilisation; }

    private static LocalDate date(String s, String what) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Give " + what + " as YYYY-MM-DD."); }
    }

    @GetMapping("/utilisation")
    @RequirePermission(PsA1.P_UTIL_READ)
    public Map<String, Object> utilisation(@RequestParam(name = "company", required = false) String company, @RequestParam("from") String from, @RequestParam("to") String to) { return utilisation.analyse(company, date(from, "from"), date(to, "to")); }
}
