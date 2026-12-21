package com.alphaxine.alphavyne.mm.internal.web;

import com.alphaxine.alphavyne.mm.api.MmB2;
import com.alphaxine.alphavyne.mm.internal.service.MmB2Flows;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Wave B2 actions of Purchasing (collective conversion of requisitions). Reports are in {@link MmB2ReportController}. */
@RestController
@RequestMapping("/api/mm/b2")
public class MmB2Controller {
    private final MmB2Flows flows;

    public MmB2Controller(MmB2Flows flows) { this.flows = flows; }

    @PostMapping("/requisitions/convert")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(MmB2.P_PRCONVERT)
    public Map<String, Object> convert(@RequestBody Map<String, Object> body) {
        return flows.convertApproved(body == null || body.get("plant") == null ? null : String.valueOf(body.get("plant")), CurrentUser.require());
    }
}
