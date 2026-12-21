package com.alphaxine.alphavyne.fi.internal.migration;

import com.alphaxine.alphavyne.fi.api.FiMigrationPermissions;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.CsvFile;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunRequest;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.RunView;
import com.alphaxine.alphavyne.fi.internal.migration.MigrationReconService.SignRequest;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Migration reconciliation (WP-15): run it, read it, download the differences and rejects, and the controller's sign-off. */
@RestController
@RequestMapping("/api/fi/migration-recon")
public class MigrationReconController {
    private final MigrationReconService service;

    public MigrationReconController(MigrationReconService service) { this.service = service; }

    @GetMapping("/templates/{kind}")
    @RequirePermission(FiMigrationPermissions.RECON_READ)
    public CsvFile template(@PathVariable("kind") String kind, @RequestParam(name = "examples", required = false) Boolean examples) {
        return service.template(kind, examples != null && examples, CurrentUser.require());
    }

    @PostMapping("/runs")
    @RequirePermission(FiMigrationPermissions.RECON_RUN)
    @ResponseStatus(HttpStatus.CREATED)
    public RunView run(@RequestBody RunRequest body) { return service.run(body, CurrentUser.require()); }

    @GetMapping("/runs")
    @RequirePermission(FiMigrationPermissions.RECON_READ)
    public List<RunView> runs(@RequestParam(name = "company", required = false) String company, @RequestParam(name = "limit", required = false) Integer limit) {
        return service.runs(company, limit == null ? 50 : limit, CurrentUser.require());
    }

    @GetMapping("/runs/{id}")
    @RequirePermission(FiMigrationPermissions.RECON_READ)
    public RunView get(@PathVariable("id") long id) { return service.get(id, CurrentUser.require()); }

    @GetMapping("/runs/{id}/downloads/{what}")
    @RequirePermission(FiMigrationPermissions.RECON_READ)
    public CsvFile csv(@PathVariable("id") long id, @PathVariable("what") String what) { return service.csv(id, what, CurrentUser.require()); }

    @PostMapping("/runs/{id}/sign-off")
    @RequirePermission(FiMigrationPermissions.RECON_SIGNOFF)
    public RunView signOff(@PathVariable("id") long id, @RequestBody SignRequest body) { return service.signOff(id, body, CurrentUser.require()); }

    @PostMapping("/runs/{id}/countersign")
    @RequirePermission(FiMigrationPermissions.RECON_SIGNOFF_DIFFERENCE)
    public RunView countersign(@PathVariable("id") long id, @RequestBody SignRequest body) { return service.countersign(id, body, CurrentUser.require()); }

    @GetMapping("/current")
    @RequirePermission(FiMigrationPermissions.RECON_READ)
    public RunView current(@RequestParam("company") String company) { return service.currentSignOff(company, CurrentUser.require()); }
}
