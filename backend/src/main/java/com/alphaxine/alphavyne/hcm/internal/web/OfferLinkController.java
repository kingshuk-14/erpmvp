package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.internal.service.HcmW2Service;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public offer acceptance (HCM-059): the one-time token in the path is the only credential; the service validates, rate-limits nothing else is exposed. */
@RestController
@RequestMapping("/api/public/offers")
public class OfferLinkController {
    private final HcmW2Service service;

    public OfferLinkController(HcmW2Service service) { this.service = service; }

    @GetMapping("/{token}")
    @PublicEndpoint
    public Map<String, Object> view(@PathVariable("token") String token) { return service.offerView(token); }

    public record Decision(String decision, String typedName, boolean confirm) {}

    @PostMapping("/{token}")
    @PublicEndpoint
    public Map<String, Object> decide(@PathVariable("token") String token, @RequestBody Decision b) { return service.offerDecide(token, b.decision(), b.typedName(), b.confirm()); }
}
