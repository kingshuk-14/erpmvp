package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.service.HcmJobs;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Runs the compliance sweep now (assign by rule, raise expiry alerts): the same work as the background job hcm-compliance-sweep. */
@RestController
@RequestMapping("/api/hcm/learning")
public class HcmJobController {
    private final HcmJobs jobs;

    public HcmJobController(HcmJobs jobs) { this.jobs = jobs; }

    @PostMapping("/sweep")
    @RequirePermission(HcmPermissions.LEARNING_ASSIGN)
    public Map<String, Object> sweep() { return jobs.sweep(CurrentUser.require().username()); }
}
