package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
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

@RestController
@RequestMapping("/api/iam/sod")
public class SodController {
    public record Active(Boolean active) {}

    private final SodService sod;

    public SodController(SodService sod) { this.sod = sod; }

    @GetMapping("/rules")
    @RequirePermission(IamPermissions.SOD_READ)
    public List<Doc> rules() { return sod.rules(); }

    @PostMapping("/rules")
    @RequirePermission(IamPermissions.SOD_UPDATE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc create(@RequestBody SodService.RuleIn body) { return sod.create(body, CurrentUser.username()); }

    @PutMapping("/rules/{code}")
    @RequirePermission(IamPermissions.SOD_UPDATE)
    public Doc setActive(@PathVariable("code") String code, @RequestBody Active body) { return sod.setActive(code, body.active() == null || body.active(), CurrentUser.username()); }

    /** Access review: every user and role currently violating an active rule. */
    @GetMapping("/violations")
    @RequirePermission(IamPermissions.SOD_READ)
    public List<SodService.Violation> violations() { return sod.violations(); }
}
