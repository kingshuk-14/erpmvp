package com.alphaxine.alphavyne.sd.internal.config;

import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.sd.internal.service.ContractService;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tools of the later sales functions: read-only, run as the asking user. */
public final class SdExtAiTools {
    private SdExtAiTools() {}

    @Component
    public static class ContractStatus implements AiTool {
        private final ContractService contracts;
        private final DocEngine engine;
        public ContractStatus(ContractService contracts, DocEngine engine) { this.contracts = contracts; this.engine = engine; }
        @Override public String name() { return "sd.get_contract_status"; }
        @Override public String description() { return "Call-off status of a sales contract or framework agreement: target, called off, delivered, billed and remaining per material and in value, and the call-off orders."; }
        @Override public String requiredPermission() { return "sd.contract.read"; }
        @Override public List<Param> parameters() { return List.of(new Param("contract", "string", "Contract number, like SC-0000001", true)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            if (!(args.get("contract") instanceof String n) || n.isBlank()) return Map.of("error", "Give the contract number.");
            try {
                engine.get("sd", SdExt.CONTRACT, n.trim(), caller);
                return contracts.status(n.trim());
            } catch (PlatformException.NotFound e) { return Map.of("error", e.getMessage()); }
        }
    }

    @Component
    public static class SuggestQuotePrice implements AiTool {
        private final com.alphaxine.alphavyne.sd.internal.service.QuoteCostingService costing;
        public SuggestQuotePrice(com.alphaxine.alphavyne.sd.internal.service.QuoteCostingService costing) { this.costing = costing; }
        @Override public String name() { return "sd.suggest_quote_price"; }
        @Override public String description() { return "Suggest a unit price for a quote or bid from the cost and margin of past deliveries of the material (statistical baseline), with a range, confidence and the history used. Advice only."; }
        @Override public String requiredPermission() { return "sd.costing.read"; }
        @Override public List<Param> parameters() { return List.of(new Param("material", "string", "Material number", true), new Param("customer", "string", "Customer number", false), new Param("qty", "string", "Quantity", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            try { return costing.suggest(args.get("material") instanceof String m ? m.trim() : null, args.get("customer") instanceof String c ? c.trim() : null, args.get("qty"), null); }
            catch (PlatformException.Invalid e) { return Map.of("error", e.getMessage()); }
        }
    }
}
