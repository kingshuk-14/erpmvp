package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.crm.internal.config.CrmA1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/**
 * Wave W1 CRM rules and reads: account classification and territories (CRM-001, CRM-024), contacts linked to several accounts (CRM-004), the owner restriction on every record kind (CRM-002), installed assets on tickets
 * (CRM-035), knowledge base search and suggestions (CRM-038), NPS (CRM-040) and automation rules (CRM-048). Everything runs from the document hooks and only while its switch is on.
 */
@Service
public class CrmW1Service {
    private static final Set<String> STOP = Set.of("the", "a", "an", "and", "or", "of", "to", "in", "is", "it", "for", "on", "with", "not", "no", "we", "our", "my", "this", "that", "are", "was", "be", "can", "cannot");
    private final RecordStores stores;
    private final ConfigApi config;
    private final Supplier<DocEngine> engines;
    private final Clock clock;
    private final EventPublisher events;
    private final MasterDataDirectory md;

    @org.springframework.beans.factory.annotation.Autowired
    public CrmW1Service(RecordStores stores, ConfigApi config, @org.springframework.context.annotation.Lazy DocEngine engine, Clock clock, EventPublisher events, MasterDataDirectory md) { this(stores, config, () -> engine, clock, events, md); }

    public CrmW1Service(RecordStores stores, ConfigApi config, Supplier<DocEngine> engines, Clock clock, EventPublisher events, MasterDataDirectory md) {
        this.stores = stores; this.config = config; this.engines = engines; this.clock = clock; this.events = events; this.md = md;
    }

    private RecordStore crm() { return stores.of("crm"); }

    private DocEngine engine() { return engines.get(); }

    private static List<String> csv(String s) {
        List<String> out = new ArrayList<>();
        if (s != null) for (String x : s.split("[,\\n]")) if (!x.trim().isEmpty()) out.add(x.trim());
        return out;
    }

    private List<Doc> activeRefs(String kind) {
        List<Doc> l = new ArrayList<>(crm().list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(1000)));
        l.sort(Comparator.<Doc, Long>comparing(r -> r.data().get("sequence") == null ? 0L : Data.lng(r.data(), "sequence")).thenComparing(Doc::number));
        return l;
    }

    // ---- CRM-024 territories and CRM-001 classification ----------------------------------------------------------------------------------------

    private static boolean listMatches(String list, String value) {
        List<String> l = csv(list);
        return l.isEmpty() || (value != null && l.stream().anyMatch(x -> x.equalsIgnoreCase(value)));
    }

    /** The first active territory whose country, region, industry and size lists all match (a blank list matches anything); null when none. */
    Doc territoryFor(String country, String region, String industry, String size) {
        for (Doc t : activeRefs(CrmW1.TERRITORY)) {
            if (!listMatches(Data.str(t.data(), "countries"), country) || !listMatches(Data.str(t.data(), "regions"), region) || !listMatches(Data.str(t.data(), "industries"), industry)) continue;
            String band = Data.str(t.data(), "sizeBands");
            if (band != null && !band.isBlank() && !band.equalsIgnoreCase(size)) continue;
            return t;
        }
        return null;
    }

    /** A new lead gets its territory and, while it has no owner, the member of the territory's owner pool with the fewest open leads. Only while crm.territory.enabled is on. */
    public Doc leadSave(Doc d, boolean creating) {
        if (!creating || !config.bool(CrmW1.CFG_TERRITORY, null)) return d;
        Doc t = territoryFor(Data.str(d.data(), "country"), Data.str(d.data(), "region"), Data.str(d.data(), "industry"), null);
        if (t == null) return d;
        Doc x = Data.str(d.data(), "territory") == null ? d.put("territory", t.number()) : d;
        String owner = Data.str(d.data(), "owner");
        if (owner != null && !owner.isBlank()) return x;
        Map<String, Long> open = new TreeMap<>();
        for (Doc l : crm().list(RecordStore.Query.of(CrmDocTypes.LEAD).limit(20000))) if (("NEW".equals(l.status()) || "QUALIFIED".equals(l.status())) && Data.str(l.data(), "owner") != null) open.merge(Data.str(l.data(), "owner"), 1L, Long::sum);
        String best = null; long load = Long.MAX_VALUE;
        for (String u : csv(Data.str(t.data(), "owners"))) if (open.getOrDefault(u, 0L) < load) { best = u; load = open.getOrDefault(u, 0L); }
        return best == null ? x : x.put("owner", best).put("assignedByTerritory", t.number());
    }

    /** An account: the country comes from the business partner when blank (only to classify; the partner is not changed) and the territory follows the rules while crm.territory.enabled is on. */
    public Doc accountSave(Doc d, boolean creating) {
        Doc x = d;
        if (Data.str(x.data(), "country") == null && d.partnerId() != null && md != null) {
            String c = md.partnerCard(d.partnerId()).map(MasterDataDirectory.PartnerCard::country).orElse(null);
            if (c != null) x = x.put("country", c);
        }
        if (config.bool(CrmW1.CFG_TERRITORY, null) && Data.str(x.data(), "territory") == null) {
            Doc t = territoryFor(Data.str(x.data(), "country"), Data.str(x.data(), "region"), Data.str(x.data(), "industry"), Data.str(x.data(), "sizeBand"));
            if (t != null) x = x.put("territory", t.number());
        }
        return x;
    }

    /** Accounts, leads and open pipeline per territory (blank territory = unassigned). */
    public Map<String, Object> territoryReport(Principal by) {
        Map<String, long[]> acc = new TreeMap<>(), leads = new TreeMap<>();
        Map<String, Map<String, long[]>> pipe = new TreeMap<>();
        for (Doc a : engine().list("crm", CrmA1Types.ACCOUNT, RecordStore.Query.of(CrmA1Types.ACCOUNT).limit(20000), by)) acc.computeIfAbsent(String.valueOf(Data.str(a.data(), "territory")), k -> new long[1])[0]++;
        for (Doc l : engine().list("crm", CrmDocTypes.LEAD, RecordStore.Query.of(CrmDocTypes.LEAD).limit(20000), by)) if ("NEW".equals(l.status()) || "QUALIFIED".equals(l.status())) leads.computeIfAbsent(String.valueOf(Data.str(l.data(), "territory")), k -> new long[1])[0]++;
        Map<String, String> terrOfCustomer = new LinkedHashMap<>();
        for (Doc a : engine().list("crm", CrmA1Types.ACCOUNT, RecordStore.Query.of(CrmA1Types.ACCOUNT).limit(20000), by)) if (a.partnerId() != null) terrOfCustomer.put(a.partnerId(), String.valueOf(Data.str(a.data(), "territory")));
        for (Doc o : engine().list("crm", CrmDocTypes.OPPORTUNITY, RecordStore.Query.of(CrmDocTypes.OPPORTUNITY).status("OPEN").limit(20000), by)) {
            String t = terrOfCustomer.getOrDefault(o.partnerId(), "null");
            long[] v = pipe.computeIfAbsent(t, k -> new TreeMap<>()).computeIfAbsent(o.currency() == null ? "?" : o.currency(), k -> new long[2]);
            v[0]++; v[1] += o.amount();
        }
        Set<String> keys = new java.util.TreeSet<>(); keys.addAll(acc.keySet()); keys.addAll(leads.keySet()); keys.addAll(pipe.keySet());
        List<Object> rows = new ArrayList<>();
        for (String k : keys) {
            String name = "null".equals(k) ? "(unassigned)" : k;
            Map<String, long[]> p = pipe.getOrDefault(k, Map.of());
            if (p.isEmpty()) rows.add(Data.mapOf("territory", name, "accounts", acc.getOrDefault(k, new long[1])[0], "openLeads", leads.getOrDefault(k, new long[1])[0], "openOpportunities", 0L, "pipelineValue", 0L, "currency", ""));
            for (Map.Entry<String, long[]> e : p.entrySet()) rows.add(Data.mapOf("territory", name, "accounts", acc.getOrDefault(k, new long[1])[0], "openLeads", leads.getOrDefault(k, new long[1])[0], "openOpportunities", e.getValue()[0], "pipelineValue", e.getValue()[1], "currency", e.getKey()));
        }
        return Data.mapOf("enabled", config.bool(CrmW1.CFG_TERRITORY, null), "rows", rows, "note", "Pipeline is the amount of open opportunities per currency, grouped by the territory of the customer's account.");
    }

    // ---- CRM-004 contact links ----------------------------------------------------------------------------------------------------------------

    public Doc contactLinkSave(Doc d, boolean creating) {
        String contact = Data.str(d.data(), "contact"), cust = Data.str(d.data(), "customer");
        for (Doc x : crm().list(RecordStore.Query.of(CrmW1.CONTACT_LINK).status("ACTIVE").limit(5000))) {
            if (x.number().equals(d.number())) continue;
            if (contact.equals(Data.str(x.data(), "contact")) && cust.equals(Data.str(x.data(), "customer"))) throw new PlatformException.Conflict("Contact " + contact + " is already linked to account " + cust + " (" + x.number() + ").");
            if (Data.bool(d.data(), "primary") && Data.bool(x.data(), "primary") && cust.equals(Data.str(x.data(), "customer"))) throw new PlatformException.Conflict("Account " + cust + " already has a primary contact (" + Data.str(x.data(), "contact") + "); end that link or clear its primary flag first.");
        }
        return d.data().get("since") == null ? d.put("since", LocalDate.now(clock).toString()) : d;
    }

    /** The accounts a contact works for: its own customer and every active link, and the contacts of an account the same way. */
    public Map<String, Object> contactAccounts(String contact, Principal by) {
        Doc c = engine().get("crm", CrmDocTypes.CONTACT, contact, by);
        List<Object> rows = new ArrayList<>();
        if (c.partnerId() != null) rows.add(Data.mapOf("customer", c.partnerId(), "role", Data.str(c.data(), "role"), "primary", false, "source", "CONTACT"));
        for (Doc l : crm().list(RecordStore.Query.of(CrmW1.CONTACT_LINK).status("ACTIVE").data("contact", contact).limit(500)))
            rows.add(Data.mapOf("customer", Data.str(l.data(), "customer"), "role", Data.str(l.data(), "role"), "primary", Data.bool(l.data(), "primary"), "source", l.number()));
        return Data.mapOf("contact", contact, "name", Data.str(c.data(), "name"), "accounts", rows);
    }

    public Map<String, Object> accountContacts(String customer, Principal by) {
        Map<String, Map<String, Object>> byContact = new LinkedHashMap<>();
        for (Doc c : engine().list("crm", CrmDocTypes.CONTACT, RecordStore.Query.of(CrmDocTypes.CONTACT).partner(customer).status("ACTIVE").limit(1000), by))
            byContact.put(c.number(), Data.mapOf("contact", c.number(), "name", Data.str(c.data(), "name"), "role", Data.str(c.data(), "role"), "email", Data.str(c.data(), "email"), "primary", false, "source", "CONTACT"));
        for (Doc l : crm().list(RecordStore.Query.of(CrmW1.CONTACT_LINK).status("ACTIVE").partner(customer).limit(1000))) {
            String cn = Data.str(l.data(), "contact");
            Doc c = crm().find(CrmDocTypes.CONTACT, cn).orElse(null);
            if (c == null || !"ACTIVE".equals(c.status())) continue;
            byContact.put(cn, Data.mapOf("contact", cn, "name", Data.str(c.data(), "name"), "role", Data.str(l.data(), "role") != null ? Data.str(l.data(), "role") : Data.str(c.data(), "role"), "email", Data.str(c.data(), "email"), "primary", Data.bool(l.data(), "primary"), "source", l.number()));
        }
        return Data.mapOf("customer", customer, "contacts", new ArrayList<Object>(byContact.values()));
    }

    // ---- CRM-002 owner restriction on every kind ----------------------------------------------------------------------------------------------

    private boolean isTeamMember(String customer, String user) {
        return customer != null && !crm().list(RecordStore.Query.of(CrmA1Types.ACCOUNT_TEAM).status("ACTIVE").partner(customer).data("user", user).limit(1)).isEmpty();
    }

    /** Contacts, activities, quotes and edits of tickets: the owner defaults to the creator and, with crm.owner.restrict_to_owner and crm.owner.restrict_all_kinds on, only owner, account team or reassigners change them. */
    public Doc ownerOnSave(Doc d, Principal by, boolean creating) {
        if (by == null) return d;
        String owner = Data.str(d.data(), "owner");
        if (creating) return owner == null && config.bool(CrmA1Config.OWNER_DEFAULT, null) ? d.put("owner", by.username()) : d;
        Doc stored = d.number() == null ? null : crm().find(d.kind(), d.number()).orElse(null);
        String was = stored == null ? null : Data.str(stored.data(), "owner");
        Doc x = owner == null && was != null ? d.put("owner", was) : d;   // an edit that leaves the owner out keeps it
        if (config.bool(CrmA1Config.OWNER_ENFORCE, null) && config.bool(CrmW1.CFG_OWNER_ALL, null) && was != null && !was.equals(by.username()) && !by.has(CrmA1Types.P_REASSIGN) && !isTeamMember(d.partnerId(), by.username()))
            throw new PlatformException.Forbidden("Only the owner (" + was + "), a member of the customer's account team or someone allowed to reassign may change " + d.number() + ".");
        return x;
    }

    /** A quote is owned by the owner of its opportunity: the same restriction applies to editing it. */
    public Doc quoteSave(Doc d, Principal by) {
        if (by == null || !config.bool(CrmA1Config.OWNER_ENFORCE, null) || !config.bool(CrmW1.CFG_OWNER_ALL, null)) return d;
        Doc opp = crm().find(CrmDocTypes.OPPORTUNITY, String.valueOf(Data.str(d.data(), "opportunity"))).orElse(null);
        String owner = opp == null ? null : Data.str(opp.data(), "owner");
        if (owner != null && !owner.equals(by.username()) && !by.has(CrmA1Types.P_REASSIGN) && !isTeamMember(d.partnerId(), by.username()))
            throw new PlatformException.Forbidden("Only the owner of opportunity " + opp.number() + " (" + owner + "), a member of the customer's account team or someone allowed to reassign may change " + d.number() + ".");
        return d;
    }

    /** An activity belongs to the record it is about: its owner is the creator (set on create) and the same rule applies. */
    public Doc activitySave(Doc d, Principal by, boolean creating) {
        if (by == null) return d;
        String owner = Data.str(d.data(), "owner");
        if (creating) return owner == null && config.bool(CrmA1Config.OWNER_DEFAULT, null) && config.bool(CrmW1.CFG_OWNER_ALL, null) ? d.put("owner", by.username()) : d;
        return ownerOnSave(d, by, false);
    }

    // ---- CRM-035 assets on tickets -----------------------------------------------------------------------------------------------------------

    public Doc ticketSave(Doc d) {
        String asset = Data.str(d.data(), "asset");
        if (asset == null || asset.isBlank()) return d;
        Doc a = crm().find(CrmW1.ASSET, asset).orElseThrow(() -> new PlatformException.Invalid("Installed asset " + asset + " does not exist."));
        if (config.bool(CrmW1.CFG_ASSET_REQUIRED, null)) {
            if (!"ACTIVE".equals(a.status())) throw new PlatformException.Invalid("Asset " + asset + " is " + a.status() + "; choose an active asset.");
            if (d.partnerId() != null && !d.partnerId().equals(a.partnerId())) throw new PlatformException.Invalid("Asset " + asset + " belongs to customer " + a.partnerId() + ", not to " + d.partnerId() + ".");
        }
        return d.data().get("product") == null && Data.str(a.data(), "product") != null ? d.put("product", Data.str(a.data(), "product")) : d;
    }

    // ---- CRM-038 knowledge base --------------------------------------------------------------------------------------------------------------

    static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String w : s.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) if (w.length() > 2 && !STOP.contains(w)) out.add(w);
        return out;
    }

    private static long score(List<String> q, Doc a) {
        List<String> title = words(Data.str(a.data(), "title")), tags = words(Data.str(a.data(), "tags")), body = words(Data.str(a.data(), "body") + " " + Data.str(a.data(), "product") + " " + Data.str(a.data(), "category"));
        long s = 0;
        for (String w : q) { if (title.contains(w)) s += 3; if (tags.contains(w)) s += 2; if (body.contains(w)) s += 1; }
        return s;
    }

    /** Published articles ranked by word matches (title 3, tags 2, text 1) with the number of times each was used as the tie-break. */
    public List<Map<String, Object>> search(String text, int limit, Principal by) {
        List<String> q = words(text);
        if (q.isEmpty()) throw new PlatformException.Invalid("Type at least one word of three letters or more.");
        List<Map<String, Object>> out = new ArrayList<>();
        List<Doc> hits = new ArrayList<>();
        for (Doc a : engine().list("crm", CrmW1.KB_ARTICLE, RecordStore.Query.of(CrmW1.KB_ARTICLE).status("PUBLISHED").limit(5000), by)) if (score(q, a) > 0) hits.add(a);
        hits.sort(Comparator.<Doc>comparingLong(a -> -score(q, a)).thenComparingLong(a -> -(a.data().get("usedCount") == null ? 0 : Data.lng(a.data(), "usedCount"))).thenComparing(Doc::number));
        for (Doc a : hits.subList(0, Math.min(hits.size(), Math.max(1, limit))))
            out.add(Data.mapOf("article", a.number(), "title", Data.str(a.data(), "title"), "category", Data.str(a.data(), "category"), "score", score(q, a), "usedCount", a.data().get("usedCount") == null ? 0L : Data.lng(a.data(), "usedCount"), "snippet", snippet(Data.str(a.data(), "body"))));
        return out;
    }

    private static String snippet(String s) { return s == null ? "" : s.length() <= 200 ? s : s.substring(0, 200) + "..."; }

    /** Articles for a ticket (by its subject and description) and the canned replies for its category. */
    public Map<String, Object> suggestions(String ticket, Principal by) {
        Doc t = engine().get("crm", CrmDocTypes.TICKET, ticket, by);
        int limit = (int) Math.max(1, config.number(CrmW1.CFG_KB_SUGGEST, null));
        String text = Data.str(t.data(), "subject") + " " + Data.str(t.data(), "description") + " " + Data.str(t.data(), "product");
        List<Map<String, Object>> arts = words(text).isEmpty() ? List.of() : search(text, limit, by);
        List<Object> replies = new ArrayList<>();
        String cat = Data.str(t.data(), "category");
        for (Doc r : activeRefs(CrmW1.CANNED_REPLY)) {
            String rc = Data.str(r.data(), "category");
            if (rc == null || rc.isBlank() || rc.equalsIgnoreCase(cat)) replies.add(Data.mapOf("reply", r.number(), "name", Data.str(r.data(), "name"), "subject", Data.str(r.data(), "subject"), "body", Data.str(r.data(), "body")));
        }
        return Data.mapOf("ticket", ticket, "articles", new ArrayList<Object>(arts), "cannedReplies", replies);
    }

    public Doc kbUse(Doc d, Map<String, Object> params, Principal by) {
        String ticket = Data.str(params, "ticket");
        engine().get("crm", CrmDocTypes.TICKET, ticket, by);
        return d.put("usedCount", (d.data().get("usedCount") == null ? 0L : Data.lng(d.data(), "usedCount")) + 1);
    }

    // ---- CRM-040 NPS ----------------------------------------------------------------------------------------------------------------------------

    public Doc csatSave(Doc d) {
        if (d.data().get("npsScore") == null) return d;
        long n = Data.lng(d.data(), "npsScore");
        if (n < 0 || n > 10) throw new PlatformException.Invalid("The NPS answer is 0 to 10.");
        return d;
    }

    /** Net promoter score of the surveys of the period that carry an NPS answer: promoters 9-10, detractors 0-6; the score is promoters minus detractors as a share of the answers, in basis points. */
    public Map<String, Object> nps(LocalDate from, LocalDate to, Principal by) {
        if (from == null || to == null || from.isAfter(to)) throw new PlatformException.Invalid("Give a date range, from not after to.");
        long p = 0, pa = 0, d = 0, total = 0;
        for (Doc c : engine().list("crm", com.alphaxine.alphavyne.crm.api.CrmB2.CSAT, RecordStore.Query.of(com.alphaxine.alphavyne.crm.api.CrmB2.CSAT).limit(20000), by)) {
            if (c.data().get("npsScore") == null || c.createdAt() == null) continue;
            String day = c.createdAt().toString().substring(0, 10);
            if (day.compareTo(from.toString()) < 0 || day.compareTo(to.toString()) > 0) continue;
            long n = Data.lng(c.data(), "npsScore");
            total++;
            if (n >= 9) p++; else if (n >= 7) pa++; else d++;
        }
        return Data.mapOf("answers", total, "promoters", p, "passives", pa, "detractors", d, "npsBp", total == 0 ? null : (p - d) * 10_000 / total, "note", "Net promoter score in basis points of the answers (2500 = 25). Surveys are recorded by a person; nothing is sent to customers (A-1433).");
    }

    // ---- CRM-048 automation rules ------------------------------------------------------------------------------------------------------------

    private static boolean holds(Doc d, Doc rule) {
        String f = Data.str(rule.data(), "field"), op = Data.str(rule.data(), "op"), v = Data.str(rule.data(), "value");
        if (f == null || f.isBlank()) return true;
        Object raw = "status".equals(f) ? d.status() : "amount".equals(f) ? (Object) d.amount() : d.data().get(f);
        String have = raw == null ? null : String.valueOf(raw);
        if (op == null || op.isBlank()) op = "EQ";
        switch (op) {
            case "BLANK": return have == null || have.isBlank();
            case "NOT_BLANK": return have != null && !have.isBlank();
            case "CONTAINS": return have != null && v != null && have.toLowerCase(Locale.ROOT).contains(v.toLowerCase(Locale.ROOT));
            default:
        }
        if (have == null || v == null) return "NE".equals(op) && !(have == null && v == null);
        int c;
        try { c = Long.compare(Long.parseLong(have.trim()), Long.parseLong(v.trim())); } catch (NumberFormatException e) { c = have.compareToIgnoreCase(v); }
        return switch (op) { case "EQ" -> c == 0; case "NE" -> c != 0; case "GT" -> c > 0; case "GE" -> c >= 0; case "LT" -> c < 0; case "LE" -> c <= 0; default -> false; };
    }

    private List<Doc> rulesFor(Doc d, String event, String transition) {
        List<Doc> out = new ArrayList<>();
        if (!config.bool(CrmW1.CFG_AUTOMATION, null)) return out;
        for (Doc r : activeRefs(CrmW1.AUTOMATION_RULE)) {
            if (!d.kind().equals(Data.str(r.data(), "object")) || !event.equals(Data.str(r.data(), "event"))) continue;
            if ("TRANSITION".equals(event) && !transition.equalsIgnoreCase(String.valueOf(Data.str(r.data(), "transition")))) continue;
            if (holds(d, r)) out.add(r);
        }
        return out;
    }

    private Object typed(Doc d, String field, String value) {
        DocType t = engine().type("crm", d.kind());
        for (DocType.Field f : t.fields()) if (f.name().equals(field)) {
            try {
                return switch (f.type()) { case NUMBER, MONEY -> Long.parseLong(value.trim()); case BOOL -> Boolean.parseBoolean(value.trim()); default -> value; };
            } catch (NumberFormatException e) { throw new PlatformException.Invalid("Automation rule: '" + value + "' is not a number for field " + field + "."); }
        }
        throw new PlatformException.Invalid("Automation rule: " + d.kind() + " has no field " + field + ".");
    }

    private Doc apply(Doc d, Doc rule, Principal by, boolean allowTask) {
        String action = Data.str(rule.data(), "action"), target = Data.str(rule.data(), "targetValue");
        switch (action) {
            case "SET_FIELD": {
                String f = Data.str(rule.data(), "targetField");
                if (f == null || f.isBlank() || target == null) throw new PlatformException.Invalid("Automation rule " + rule.number() + " (SET_FIELD) names no field or value.");
                return d.put(f, typed(d, f, target));
            }
            case "BLOCK":
                if (by != null && by.has(CrmW1.P_AUTOMATION_OVERRIDE)) return d;
                throw new PlatformException.Invalid(target == null || target.isBlank() ? "Automation rule " + rule.number() + " (" + Data.str(rule.data(), "name") + ") does not allow this." : target);
            case "NOTIFY":
                events.publish("crm.automation.notify", null, Data.mapOf("rule", rule.number(), "kind", d.kind(), "number", d.number(), "message", target == null ? "" : target));
                return d;
            case "CREATE_TASK":
                if (!allowTask || d.number() == null) return d;
                engine().create("crm", CrmDocTypes.ACTIVITY, Data.mapOf("type", "TASK", "subject", target == null || target.isBlank() ? Data.str(rule.data(), "name") : target, "relatedKind", d.kind(), "relatedNumber", d.number(), "dueDate", LocalDate.now(clock).plusDays(2).toString(), "owner", Data.str(d.data(), "owner") == null ? (by == null ? null : by.username()) : Data.str(d.data(), "owner")), null, by);
                return d;
            default: return d;
        }
    }

    /** SET_FIELD and BLOCK rules of event SAVE. NOTIFY and CREATE_TASK need a number and run on transitions. */
    public Doc automationSave(Doc d, Principal by) {
        Doc x = d;
        for (Doc r : rulesFor(d, "SAVE", null)) x = apply(x, r, by, false);
        return x;
    }

    public Doc automationTransition(Doc d, String action, Principal by) {
        Doc x = d;
        for (Doc r : rulesFor(d, "TRANSITION", action)) if (!"ROUTE_APPROVAL".equals(Data.str(r.data(), "action"))) x = apply(x, r, by, true);
        return x;
    }

    public boolean routesThroughApproval(Doc d, String action) {
        for (Doc r : rulesFor(d, "TRANSITION", action)) if ("ROUTE_APPROVAL".equals(Data.str(r.data(), "action"))) return true;
        return false;
    }
}
