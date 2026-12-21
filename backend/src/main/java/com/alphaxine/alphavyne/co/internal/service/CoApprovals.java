package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import org.springframework.stereotype.Component;

/** Approval routing of Controlling actions (CO-075): the actions named in co.approval.actions go through the approval chain of their document type. Blank (default) = none. */
@Component
public class CoApprovals {
    private final ConfigApi config;

    public CoApprovals(ConfigApi config) { this.config = config; }

    public boolean required(String kind, String action, String company) {
        String list = config.string(CoB2.CFG_APPROVAL_ACTIONS, company);
        if (list == null || list.isBlank()) return false;
        for (String x : list.split(",")) if (x.trim().equalsIgnoreCase(kind + "." + action)) return true;
        return false;
    }
}
