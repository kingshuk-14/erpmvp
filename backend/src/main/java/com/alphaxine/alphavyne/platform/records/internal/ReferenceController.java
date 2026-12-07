package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin Console: module configuration (reference data). Each kind additionally needs the module's own read / update permission. */
@RestController
@RequestMapping("/api/config/reference")
public class ReferenceController {
    public record KindView(String module, String kind, String label, List<DocType.Field> fields, boolean canUpdate) {}

    private final ReferenceService service;

    public ReferenceController(ReferenceService service) { this.service = service; }

    @GetMapping("/kinds")
    @RequirePermission(RecordPermissions.REFERENCE_READ)
    public List<KindView> kinds() {
        Principal p = CurrentUser.require();
        return service.kinds().stream().filter(k -> p.has(k.readPermission()))
                .map(k -> new KindView(k.module(), k.kind(), k.label(), k.fields(), p.has(k.updatePermission()) && p.has(RecordPermissions.REFERENCE_UPDATE))).toList();
    }

    @GetMapping("/{module}/{kind}")
    @RequirePermission(RecordPermissions.REFERENCE_READ)
    public List<Doc> list(@PathVariable("module") String module, @PathVariable("kind") String kind) {
        return service.list(module, kind, CurrentUser.require());
    }

    @PostMapping("/{module}/{kind}")
    @RequirePermission(RecordPermissions.REFERENCE_UPDATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@PathVariable("module") String module, @PathVariable("kind") String kind, @RequestBody ReferenceService.Change body) {
        return service.create(module, kind, body, CurrentUser.require());
    }

    @PutMapping("/{module}/{kind}/{code}")
    @RequirePermission(RecordPermissions.REFERENCE_UPDATE)
    public Doc update(@PathVariable("module") String module, @PathVariable("kind") String kind, @PathVariable("code") String code,
                      @RequestBody ReferenceService.Change body) {
        return service.update(module, kind, code, body, CurrentUser.require());
    }
}
