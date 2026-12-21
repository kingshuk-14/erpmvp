package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.internal.service.HcmW3Service;
import com.alphaxine.alphavyne.platform.security.PublicEndpoint;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public pages reached by a one-time or time-limited token in the path (HCM-063 pre-boarding, HCM-062 opt-out). The token is the only credential; the service validates it and shows nothing about other people. */
@RestController
@RequestMapping("/api/public")
public class HcmW3PublicController {
    private final HcmW3Service service;

    public HcmW3PublicController(HcmW3Service service) { this.service = service; }

    @GetMapping("/preboarding/{token}")
    @PublicEndpoint
    public Map<String, Object> view(@PathVariable("token") String token) { return service.preboardView(token); }

    public record Done(String task, String note) {}

    @PostMapping("/preboarding/{token}/complete")
    @PublicEndpoint
    public Map<String, Object> complete(@PathVariable("token") String token, @RequestBody Done b) { return service.preboardComplete(token, b.task(), b.note()); }

    @PostMapping("/nurture/optout/{token}")
    @PublicEndpoint
    public Map<String, Object> optOut(@PathVariable("token") String token) { return service.optOut(token); }
}
