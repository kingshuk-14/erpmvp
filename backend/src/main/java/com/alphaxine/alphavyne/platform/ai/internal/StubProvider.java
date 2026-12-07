package com.alphaxine.alphavyne.platform.ai.internal;

import com.alphaxine.alphavyne.platform.common.Json;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic keyword-based stand-in for a language model. It is NOT an LLM: it exists so the gateway
 * (permissions, tool calling, audit, delimiting) can be built and tested without a model endpoint.
 */
@Component
public class StubProvider implements AiProvider {
    static final Pattern QUOTED = Pattern.compile("[\"'‘’“”]([^\"'‘’“”]{2,80})[\"'‘’“”]");
    static final Pattern NAMED = Pattern.compile("(?:named|called|for|matching)\\s+([A-Za-z0-9][A-Za-z0-9 &.\\-]{1,60})$");
    static final Pattern DOCNO = Pattern.compile("[A-Z]{2,5}-\\d{4,10}");

    @Override public String id() { return "stub"; }

    @Override
    public Step next(Request r) {
        List<Message> ms = r.messages();
        Message last = ms.get(ms.size() - 1);
        if ("TOOL".equals(last.role())) return summarise(last);
        String text = last.content() == null ? "" : last.content();
        String lower = text.toLowerCase(Locale.ROOT);
        boolean hasTb = has(r, "fi.get_trial_balance");
        boolean hasBp = has(r, "masterdata.search_business_partners");

        if (lower.contains("trial balance")) {
            if (!hasTb) return new Answer("I can't look at the trial balance for your account: it needs Finance report access, which you don't have.");
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("framework", lower.contains("us gaap") || lower.contains("us-gaap") ? "US_GAAP" : "IND_AS");
            return new ToolCall("fi.get_trial_balance", args);
        }
        if (lower.contains("invoice") && (lower.contains("why") || lower.contains("exception") || lower.contains("blocked") || lower.contains("match"))) {
            if (!has(r, "mm.explain_invoice_exception")) return new Answer("I can't explain invoice matches for your account: it needs the match preview permission, which you don't have.");
            Matcher n = DOCNO.matcher(text);
            if (!n.find()) return new Answer("Which invoice? Give its document number, for example INV-0000012.");
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("invoice", n.group());
            return new ToolCall("mm.explain_invoice_exception", args);
        }
        if (lower.contains("purchase order") || lower.matches(".*\\bpos?\\b.*")) {
            if (!has(r, "mm.search_purchase_orders")) return new Answer("I can't search purchase orders for your account: it needs purchase order read access, which you don't have.");
            Map<String, Object> args = new LinkedHashMap<>();
            for (String st : new String[] {"partially_received", "released", "received", "draft", "cancelled", "closed"}) if (lower.contains(st.replace('_', ' ')) || lower.contains(st)) { args.put("status", st.toUpperCase()); break; }
            return new ToolCall("mm.search_purchase_orders", args);
        }
        if (lower.contains("stock") || lower.contains("inventory")) {
            if (!has(r, "mm.get_stock")) return new Answer("I can't look at stock for your account: it needs stock read access, which you don't have.");
            return new ToolCall("mm.get_stock", new LinkedHashMap<>());
        }
        if (lower.contains("asset register") || lower.contains("fixed asset")) {
            if (!has(r, "fi.get_asset_register")) return new Answer("I can't look at the asset register for your account: it needs the asset register permission, which you don't have.");
            return new ToolCall("fi.get_asset_register", new LinkedHashMap<>());
        }
        if (lower.contains("open item") || lower.contains("payable") || lower.contains("receivable")) {
            if (!has(r, "fi.get_open_items")) return new Answer("I can't look at open items for your account: it needs open item read access, which you don't have.");
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("subledger", lower.contains("receivable") || lower.contains("customer") ? "AR" : "AP");
            return new ToolCall("fi.get_open_items", args);
        }
        if (lower.contains("partner") || lower.contains("customer") || lower.contains("vendor") || lower.contains("supplier")) {
            if (!hasBp) return new Answer("I can't search business partners for your account: it needs master data read access, which you don't have.");
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("query", extractQuery(text));
            if (lower.contains("vendor") || lower.contains("supplier")) args.put("role", "VENDOR");
            else if (lower.contains("customer")) args.put("role", "CUSTOMER");
            return new ToolCall("masterdata.search_business_partners", args);
        }
        String avail = r.tools().isEmpty() ? "none for your account" : String.join(", ", r.tools().stream().map(ToolSpec::name).toList());
        return new Answer("I can answer questions through these tools: " + avail
                + ". Try \"show the trial balance\" or \"find customer Acme\". (Stub provider: keyword matching, not a language model.)");
    }

    private static boolean has(Request r, String tool) { return r.tools().stream().anyMatch(t -> t.name().equals(tool)); }

    static String extractQuery(String text) {
        Matcher q = QUOTED.matcher(text);
        if (q.find()) return q.group(1).trim();
        Matcher n = NAMED.matcher(text.trim().replaceAll("[?.!]+$", ""));
        if (n.find()) return n.group(1).trim();
        return "";
    }

    @SuppressWarnings("unchecked")
    private Step summarise(Message m) {
        String body = m.content() == null ? "" : m.content();
        int s = body.indexOf('>');
        int e = body.lastIndexOf("</");
        String json = s >= 0 && e > s ? body.substring(s + 1, e).trim() : body;
        Object data;
        try { data = Json.parse(json); } catch (RuntimeException ex) { return new Answer("The tool returned data I could not read."); }
        if (!(data instanceof Map)) return new Answer("The tool returned an unexpected result.");
        Map<String, Object> d = (Map<String, Object>) data;
        if (d.containsKey("error")) return new Answer("The tool could not complete: " + d.get("error"));
        if ("mm.explain_invoice_exception".equals(m.toolName())) {
            if (d.get("exceptions") instanceof List<?> ex && !ex.isEmpty()) return new Answer("Invoice " + d.get("invoice") + " (" + d.get("status") + ") does not match order " + d.get("po") + ": " + String.join(" ", ex.stream().map(String::valueOf).toList()));
            if (d.containsKey("clean")) return new Answer("Invoice " + d.get("invoice") + " (" + d.get("status") + ") matches order " + d.get("po") + " and the receipts within tolerance.");
            return new Answer("Invoice " + d.get("invoice") + " (" + d.get("status") + "): " + d.get("error"));
        }
        if ("mm.search_purchase_orders".equals(m.toolName())) {
            StringBuilder sb = new StringBuilder(d.get("orders") + " purchase order(s)");
            if (d.get("rows") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> p) sb.append("; ").append(p.get("number")).append(" ").append(p.get("status")).append(" vendor ").append(p.get("vendor")).append(" received ").append(p.get("received")).append("/").append(p.get("ordered"));
            return new Answer(sb.toString());
        }
        if ("mm.get_stock".equals(m.toolName())) {
            return new Answer(d.get("count") + " stock row(s), total quantity " + d.get("totalQuantity") + ".");
        }
        if ("fi.get_trial_balance".equals(m.toolName())) {
            return new Answer("Trial balance (" + d.get("framework") + "): " + d.get("accountCount") + " accounts with balances, total debit "
                    + d.get("totalDebit") + " and total credit " + d.get("totalCredit") + " (minor units, " + d.get("currency") + "). "
                    + (Boolean.TRUE.equals(d.get("balanced")) ? "The books balance." : "WARNING: debits and credits differ."));
        }
        if ("fi.get_asset_register".equals(m.toolName())) {
            return new Answer("Asset register of company " + d.get("companyCode") + ": " + d.get("assets") + " assets, cost " + d.get("totalCost") + ", accumulated depreciation "
                    + d.get("totalAccumulatedDepreciation") + ", net book value " + d.get("totalNetBookValue") + " (minor units).");
        }
        if ("fi.get_open_items".equals(m.toolName())) {
            return new Answer(d.get("openItems") + " open " + d.get("subledger") + " items in company " + d.get("companyCode") + ", total " + d.get("totalOpenLocal")
                    + " (local minor units), oldest dated " + d.get("oldestItemDate") + ".");
        }
        if ("masterdata.search_business_partners".equals(m.toolName())) {
            Object list = d.get("partners");
            if (list instanceof List<?> l && !l.isEmpty()) {
                StringBuilder sb = new StringBuilder("Found " + l.size() + " business partner(s): ");
                boolean first = true;
                for (Object o : l) {
                    if (!(o instanceof Map<?, ?> p)) continue;
                    if (!first) sb.append("; ");
                    first = false;
                    sb.append(p.get("name")).append(" (").append(p.get("number")).append(", ").append(p.get("roles")).append(")");
                }
                return new Answer(sb.toString());
            }
            return new Answer("No business partners matched.");
        }
        return new Answer("Done.");
    }
}
