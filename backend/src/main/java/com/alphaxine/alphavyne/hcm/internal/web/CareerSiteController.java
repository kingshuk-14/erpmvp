package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.internal.service.CareerPublicService;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public, unauthenticated career-site endpoints (HCM-009). Everything is validated and rate limited in {@link CareerPublicService}. */
@RestController
@RequestMapping("/api/public/careers")
public class CareerSiteController {
    private final CareerPublicService service;

    public CareerSiteController(CareerPublicService service) { this.service = service; }

    @GetMapping("/{slug}")
    @PublicEndpoint
    public Map<String, Object> page(@PathVariable("slug") String slug, @RequestHeader(name = "X-Forwarded-For", required = false) String forwardedFor) {
        return service.page(slug, service.clientOf(forwardedFor));
    }

    @PostMapping("/{slug}/apply")
    @PublicEndpoint
    public CareerPublicService.Outcome apply(@PathVariable("slug") String slug, @RequestBody Map<String, Object> body, @RequestHeader(name = "X-Forwarded-For", required = false) String forwardedFor) {
        return service.apply(slug, body, service.clientOf(forwardedFor));
    }
}
