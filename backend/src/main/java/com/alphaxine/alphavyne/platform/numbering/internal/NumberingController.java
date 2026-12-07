package com.alphaxine.alphavyne.platform.numbering.internal;

import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingPermissions;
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
@RequestMapping("/api/numbering")
public class NumberingController {
    public record RangeView(long id, String objectKey, String scope, int fiscalYear, String prefix, int padLength,
                            long nextValue, long maxValue, boolean active, String description, int version, String nextExample) {
        static RangeView of(NumberRange r) {
            return new RangeView(r.id(), r.objectKey(), r.scope(), r.fiscalYear(), r.prefix(), r.padLength(), r.nextValue(),
                    r.maxValue(), r.active(), r.description(), r.version(), r.example());
        }
    }

    private final NumberingService service;

    public NumberingController(NumberingService service) { this.service = service; }

    @GetMapping("/ranges")
    @RequirePermission(NumberingPermissions.RANGE_READ)
    public List<RangeView> ranges() { return service.list().stream().map(RangeView::of).toList(); }

    @PostMapping("/ranges")
    @RequirePermission(NumberingPermissions.RANGE_CREATE)
    @ResponseStatus(HttpStatus.CREATED)
    public RangeView create(@RequestBody NumberingService.RangeRequest r) {
        return RangeView.of(service.create(r, CurrentUser.username()));
    }

    @PutMapping("/ranges/{id}")
    @RequirePermission(NumberingPermissions.RANGE_UPDATE)
    public RangeView update(@PathVariable("id") long id, @RequestBody NumberingService.RangeRequest r) {
        return RangeView.of(service.update(id, r, CurrentUser.username()));
    }
}
