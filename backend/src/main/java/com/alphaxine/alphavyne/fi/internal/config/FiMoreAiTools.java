package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiAssetPermissions;
import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.internal.domain.OpenItem;
import com.alphaxine.alphavyne.fi.internal.service.AssetService;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import com.alphaxine.alphavyne.fi.internal.service.SubledgerService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Read-only copilot tools over FI data: the fixed-asset register and AP / AR open items. They run as the caller, in the caller's company scope. */
@Component
public class FiMoreAiTools {
    static String company(Map<String, Object> args, Principal caller, CompanyService companies) {
        String cc = args.get("companyCode") instanceof String c && !c.isBlank() ? c.trim() : null;
        if (cc == null) {
            cc = companies.companies().stream().map(x -> x.code()).filter(x -> caller.canAccess(Principal.SCOPE_COMPANY_CODE, x)).findFirst()
                    .orElseThrow(() -> new PlatformException.Invalid("No company code is set up in Finance, or none is in your scope."));
        }
        if (!caller.canAccess(Principal.SCOPE_COMPANY_CODE, cc)) throw new PlatformException.Forbidden("You have no access to company code " + cc + ".");
        return cc;
    }

    @Component
    public static class AssetRegisterTool implements AiTool {
        private final AssetService assets;
        private final CompanyService companies;

        public AssetRegisterTool(AssetService assets, CompanyService companies) { this.assets = assets; this.companies = companies; }

        @Override public String name() { return "fi.get_asset_register"; }
        @Override public String description() { return "Summarise the fixed-asset register: asset count, total cost, accumulated depreciation, net book value and the largest assets."; }
        @Override public String requiredPermission() { return FiAssetPermissions.REGISTER_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("companyCode", "string", "Company code; default = the first you may access", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            String cc = company(args, caller, companies);
            AssetService.Register r = assets.register(cc, null);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("companyCode", cc);
            out.put("assets", (long) r.rows().size());
            out.put("totalCost", r.totalCost());
            out.put("totalAccumulatedDepreciation", r.totalAccumulated());
            out.put("totalNetBookValue", r.totalNetBookValue());
            List<Object> top = new ArrayList<>();
            r.rows().stream().sorted((a, b) -> Long.compare(b.netBookValue(), a.netBookValue())).limit(5).forEach(x -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("asset", x.asset()); m.put("description", x.description()); m.put("class", x.assetClass()); m.put("netBookValue", x.netBookValue());
                top.add(m);
            });
            out.put("largestByNetBookValue", top);
            return out;
        }
    }

    @Component
    public static class OpenItemsTool implements AiTool {
        private final SubledgerService sub;
        private final CompanyService companies;

        public OpenItemsTool(SubledgerService sub, CompanyService companies) { this.sub = sub; this.companies = companies; }

        @Override public String name() { return "fi.get_open_items"; }
        @Override public String description() { return "Summarise open vendor (AP) or customer (AR) items: count, total open amount in local currency, oldest item date, optionally for one partner."; }
        @Override public String requiredPermission() { return FiPermissions.OPEN_ITEM_READ; }
        @Override public List<Param> parameters() {
            return List.of(new Param("subledger", "string", "AP (vendors, default) or AR (customers)", false), new Param("partner", "string", "Business partner number", false),
                    new Param("companyCode", "string", "Company code; default = the first you may access", false));
        }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            String cc = company(args, caller, companies);
            String sl = "AR".equalsIgnoreCase(String.valueOf(args.get("subledger"))) ? "AR" : "AP";
            String partner = args.get("partner") instanceof String p && !p.isBlank() ? p.trim() : null;
            List<OpenItem> items = sub.openItems(cc, sl, partner, true);
            long total = 0;
            String oldest = null;
            for (OpenItem i : items) { total += i.residualLocal(); if (oldest == null || i.itemDate().toString().compareTo(oldest) < 0) oldest = i.itemDate().toString(); }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("companyCode", cc); out.put("subledger", sl); out.put("openItems", (long) items.size()); out.put("totalOpenLocal", total); out.put("oldestItemDate", oldest);
            return out;
        }
    }
}
