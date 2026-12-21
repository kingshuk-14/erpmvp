package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.workflow.api.ApproverRelation;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Approver relation for approval chain steps (PLATFORM-046): the line manager of the employee a HCM document is about. Only an active manager with a login counts; anything else yields nobody and the submission is refused. */
@Component
public class HcmApprovers implements ApproverRelation {
    private final HcmCore core;
    public HcmApprovers(HcmCore core) { this.core = core; }

    @Override public String relation() { return "hcm.employee_manager"; }

    @Override public String description() { return "The line manager of the employee the HCM document is about (their login)"; }

    @Override
    public Optional<String> approver(String docType, String docId) {
        if (docType == null || !docType.startsWith("hcm.") || docId == null) return Optional.empty();
        String kind = docType.substring(4);
        Optional<Doc> doc = core.store().find(kind, docId);
        String emp = HcmDocTypes.EMPLOYEE.equals(kind) ? docId : doc.map(d -> Data.str(d.data(), "employee")).orElse(null);
        if (emp == null) return Optional.empty();
        String mgr = core.store().find(HcmDocTypes.EMPLOYEE, emp).map(e -> Data.str(e.data(), "manager")).orElse(null);
        if (mgr == null) return Optional.empty();
        return core.store().find(HcmDocTypes.EMPLOYEE, mgr).filter(m -> "ACTIVE".equals(m.status())).map(m -> Data.str(m.data(), "userName")).filter(u -> !u.isBlank());
    }
}
