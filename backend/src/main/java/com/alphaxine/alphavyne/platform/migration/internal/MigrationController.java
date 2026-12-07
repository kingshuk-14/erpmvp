package com.alphaxine.alphavyne.platform.migration.internal;

import com.alphaxine.alphavyne.platform.migration.api.MigrationPermissions;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.BatchView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.CsvFile;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.ImporterView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.RowView;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageRequest;
import com.alphaxine.alphavyne.platform.migration.internal.MigrationService.StageResult;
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

/**
 * Data migration (pilot cut-over): upload a CSV, map its columns, validate, preview the problems, commit, roll back. Every endpoint needs a generic
 * migration permission; the importer's own permission (module.object.import) is checked in the service as well.
 */
@RestController
@RequestMapping("/api/migration")
public class MigrationController {
    public record CommitRequest(String mode, Integer chunkSize) {}

    private final MigrationService service;
    private final ImportRunner runner;

    public MigrationController(MigrationService service, ImportRunner runner) {
        this.service = service;
        this.runner = runner;
    }

    @GetMapping("/importers")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public List<ImporterView> importers() { return service.importers(CurrentUser.require()); }

    @GetMapping("/importers/{code}/template")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public CsvFile template(@PathVariable("code") String code, @RequestParam(name = "examples", required = false) Boolean examples) {
        return service.template(code, examples != null && examples, CurrentUser.require());
    }

    @PostMapping("/batches")
    @RequirePermission(MigrationPermissions.IMPORT_STAGE)
    @ResponseStatus(HttpStatus.CREATED)
    public StageResult stage(@RequestBody StageRequest body) { return service.stage(body, CurrentUser.require(), false); }

    @GetMapping("/batches")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public List<BatchView> batches(@RequestParam(name = "importer", required = false) String importer, @RequestParam(name = "status", required = false) String status,
                                   @RequestParam(name = "limit", required = false) Integer limit) {
        return service.batches(importer, status, limit == null ? 50 : limit, CurrentUser.require());
    }

    @GetMapping("/batches/{id}")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public BatchView batch(@PathVariable("id") long id) { return service.batch(id, CurrentUser.require()); }

    @GetMapping("/batches/{id}/rows")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public List<RowView> rows(@PathVariable("id") long id, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "limit", required = false) Integer limit) {
        return service.rows(id, status, limit == null ? 500 : limit, CurrentUser.require());
    }

    @GetMapping("/batches/{id}/errors")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public CsvFile errors(@PathVariable("id") long id) { return service.errorsCsv(id, CurrentUser.require()); }

    @GetMapping("/batches/{id}/result")
    @RequirePermission(MigrationPermissions.IMPORT_READ)
    public CsvFile result(@PathVariable("id") long id) { return service.resultCsv(id, CurrentUser.require()); }

    @PostMapping("/batches/{id}/validate")
    @RequirePermission(MigrationPermissions.IMPORT_STAGE)
    public StageResult validate(@PathVariable("id") long id) { return service.revalidate(id, CurrentUser.require()); }

    @PostMapping("/batches/{id}/commit")
    @RequirePermission(MigrationPermissions.IMPORT_COMMIT)
    public BatchView commit(@PathVariable("id") long id, @RequestBody CommitRequest body) {
        return runner.commit(id, body == null ? null : body.mode(), body == null || body.chunkSize() == null ? 0 : body.chunkSize(), CurrentUser.require());
    }

    @PostMapping("/batches/{id}/rollback")
    @RequirePermission(MigrationPermissions.IMPORT_ROLLBACK)
    public BatchView rollback(@PathVariable("id") long id) { return service.rollback(id, CurrentUser.require()); }

    @PostMapping("/batches/{id}/discard")
    @RequirePermission(MigrationPermissions.IMPORT_STAGE)
    public BatchView discard(@PathVariable("id") long id) { return service.discard(id, CurrentUser.require()); }
}
