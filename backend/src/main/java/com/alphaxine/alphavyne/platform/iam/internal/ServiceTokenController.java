package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Client-credentials token for a service account (PLATFORM-014). Public: the client secret is the authorisation; throttled and audited in {@link ServiceAccountService}. */
@RestController
@RequestMapping("/api/auth")
public class ServiceTokenController {
    public record Credentials(String clientId, String clientSecret) {}

    private final ServiceAccountService svc;

    public ServiceTokenController(ServiceAccountService svc) { this.svc = svc; }

    @PostMapping("/service-token")
    @PublicEndpoint
    public ServiceAccountService.Token serviceToken(@RequestBody Credentials c) { return svc.token(c.clientId(), c.clientSecret()); }
}
