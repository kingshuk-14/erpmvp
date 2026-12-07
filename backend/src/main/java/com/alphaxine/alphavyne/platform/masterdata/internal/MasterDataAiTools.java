package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.masterdata.api.BusinessPartnerSearch;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataPermissions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tool: search business partners. Read-only; offered only to users holding masterdata.business_partner.read. */
@Component
public class MasterDataAiTools implements AiTool {
    private final BusinessPartnerSearch search;

    public MasterDataAiTools(BusinessPartnerSearch search) { this.search = search; }

    @Override public String name() { return "masterdata.search_business_partners"; }

    @Override public String description() { return "Search business partners (customers, vendors, employees, banks) by name or number."; }

    @Override public String requiredPermission() { return MasterDataPermissions.BP_READ; }

    @Override public List<Param> parameters() {
        return List.of(new Param("query", "string", "Part of the name or the partner number (may be empty to list the first partners)", false),
                new Param("role", "string", "Optional: CUSTOMER, VENDOR, EMPLOYEE or BANK", false));
    }

    @Override
    public Object execute(Map<String, Object> args, Principal caller) {
        String q = args.get("query") instanceof String s ? s : null;
        String role = args.get("role") instanceof String s ? s : null;
        var found = search.search(q, role, 10);
        List<Object> out = new java.util.ArrayList<>();
        for (var p : found) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("number", p.number()); m.put("name", p.name()); m.put("kind", p.kind()); m.put("country", p.country());
            m.put("roles", p.roles()); m.put("active", p.active());
            out.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("partners", out);
        return res;
    }
}
