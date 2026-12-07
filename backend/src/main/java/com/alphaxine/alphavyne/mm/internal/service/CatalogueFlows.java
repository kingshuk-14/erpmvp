package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.api.PunchOutProvider;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Digital procurement of indirect items (MM-010): e-catalogues imported from CSV (validated all-or-nothing, with a dry run), a catalogue search, a cart that becomes a purchase
 * requisition (draft; the normal approval chain applies from there) and punch-out sessions through the {@link PunchOutProvider} adapter.
 * Only catalogue items that name a material can be ordered: the requisition needs one, and mapping an item to a material is a master-data decision.
 */
@Service
public class CatalogueFlows {
    public record Import(String vendor, String name, String currency, String validFrom, String validTo, String csv, boolean dryRun) {}
    public record CartItem(String catalogue, String sku, BigDecimal qty) {}
    public record Cart(String companyCode, String plant, String note, List<CartItem> items) {}

    private final DocEngine engine;
    private final RecordStores stores;
    private final MasterDataDirectory md;
    private final ConfigApi config;
    private final Clock clock;
    private final List<PunchOutProvider> providers;

    public CatalogueFlows(DocEngine engine, RecordStores stores, MasterDataDirectory md, ConfigApi config, Clock clock, List<PunchOutProvider> providers) {
        this.engine = engine; this.stores = stores; this.md = md; this.config = config; this.clock = clock; this.providers = providers;
    }

    private RecordStore store() { return stores.of("mm"); }

    // ---- import ---------------------------------------------------------------------------------------------------------------------------

    static List<String> csvRow(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) { if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; } else if (c == '"') q = false; else cur.append(c); }
            else if (c == '"') q = true; else if (c == ',') { out.add(cur.toString().trim()); cur.setLength(0); } else cur.append(c);
        }
        out.add(cur.toString().trim());
        return out;
    }

    /** Validates a catalogue file (columns sku, description, uom, unitPrice; optional material, leadTimeDays, class; prices in major units) and, unless dry run, stores it as a draft catalogue. */
    @Transactional
    public Map<String, Object> importCsv(Import in, Principal by) {
        List<String> errors = new ArrayList<>();
        if (in.csv() == null || in.csv().isBlank()) throw new PlatformException.Invalid("The catalogue file is empty.");
        if (in.currency() == null || md.currencyMinorUnits(in.currency()).isEmpty()) throw new PlatformException.Invalid("Currency " + in.currency() + " does not exist.");
        int exp = md.currencyMinorUnits(in.currency()).get();
        String[] rows = in.csv().replace("\r", "").split("\n");
        List<String> head = csvRow(rows[0]).stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        for (String need : List.of("sku", "description", "uom", "unitprice")) if (!head.contains(need)) errors.add("Header: column " + need + " is missing (columns: sku, description, uom, unitPrice, material, leadTimeDays, class).");
        long max = config.number(MmMaterialsConfigKeys.CATALOG_MAX_ROWS, null);
        if (rows.length - 1 > max) errors.add("The file has more than " + max + " rows (config " + MmMaterialsConfigKeys.CATALOG_MAX_ROWS + ").");
        List<Map<String, Object>> lines = new ArrayList<>();
        Set<String> skus = new HashSet<>();
        if (errors.isEmpty()) {
            for (int r = 1; r < rows.length; r++) {
                if (rows[r].isBlank()) continue;
                List<String> c = csvRow(rows[r]);
                java.util.function.Function<String, String> col = n -> { int i = head.indexOf(n); return i < 0 || i >= c.size() || c.get(i).isBlank() ? null : c.get(i); };
                String where = "Row " + (r + 1) + ": ";
                String sku = col.apply("sku"), desc = col.apply("description"), uom = col.apply("uom"), price = col.apply("unitprice"), mat = col.apply("material"), lead = col.apply("leadtimedays");
                int before = errors.size();
                if (sku == null) errors.add(where + "no article number."); else if (!skus.add(sku)) errors.add(where + "article number " + sku + " appears twice.");
                if (desc == null) errors.add(where + "no description.");
                if (uom == null || !md.uomExists(uom)) errors.add(where + "unit " + uom + " does not exist.");
                long minor = 0;
                try { minor = new BigDecimal(price).setScale(exp, RoundingMode.UNNECESSARY).movePointRight(exp).longValueExact(); if (minor < 0) errors.add(where + "negative price."); }
                catch (NullPointerException | NumberFormatException | ArithmeticException e) { errors.add(where + "price '" + price + "' is not an amount with at most " + exp + " decimals."); }
                if (mat != null && !md.materialExists(mat)) errors.add(where + "material " + mat + " does not exist.");
                Long leadDays = null;
                if (lead != null) { try { leadDays = Long.parseLong(lead); if (leadDays < 0) errors.add(where + "negative lead time."); } catch (NumberFormatException e) { errors.add(where + "lead time '" + lead + "' is not a whole number of days."); } }
                if (errors.size() > before) continue;
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("sku", sku); l.put("description", desc); l.put("uom", uom); l.put("unitPrice", minor);
                if (mat != null) l.put("material", mat);
                if (leadDays != null) l.put("leadTimeDays", leadDays);
                if (col.apply("class") != null) l.put("classCode", col.apply("class"));
                lines.add(l);
            }
            if (lines.isEmpty() && errors.isEmpty()) errors.add("The file has no item rows.");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dryRun", in.dryRun()); out.put("rows", Math.max(0, rows.length - 1)); out.put("accepted", lines.size()); out.put("errors", errors);
        if (!errors.isEmpty()) {
            if (in.dryRun()) return out;
            throw new PlatformException.Invalid(errors);
        }
        out.put("unmapped", lines.stream().filter(l -> l.get("material") == null).count());
        if (in.dryRun()) return out;
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("vendor", in.vendor()); h.put("name", in.name()); h.put("currency", in.currency()); h.put("validFrom", in.validFrom() == null || in.validFrom().isBlank() ? LocalDate.now(clock).toString() : in.validFrom());
        if (in.validTo() != null && !in.validTo().isBlank()) h.put("validTo", in.validTo());
        h.put("source", "IMPORT");
        Doc c = engine.create("mm", MmMaterialsDocTypes.CATALOG, h, lines, by);
        out.put("catalogue", c.number());
        return out;
    }

    // ---- search -----------------------------------------------------------------------------------------------------------------------------

    /** Items of the catalogues that are active and valid today, matching the text in article number or description (and the vendor when given). */
    public List<Map<String, Object>> search(String text, String vendor, Principal by) {
        String t = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc c : engine.list("mm", MmMaterialsDocTypes.CATALOG, RecordStore.Query.of(MmMaterialsDocTypes.CATALOG).status("ACTIVE").limit(1000), by)) {
            if (vendor != null && !vendor.isBlank() && !vendor.equals(Data.str(c.data(), "vendor"))) continue;
            if (!validOn(c, today)) continue;
            for (Map<String, Object> l : Data.lines(c.data())) {
                if (!t.isEmpty() && !(String.valueOf(l.get("sku")).toLowerCase(Locale.ROOT).contains(t) || String.valueOf(l.get("description")).toLowerCase(Locale.ROOT).contains(t))) continue;
                Map<String, Object> m = new LinkedHashMap<>(l);
                m.put("catalogue", c.number()); m.put("vendor", Data.str(c.data(), "vendor")); m.put("currency", c.currency()); m.put("orderable", l.get("material") != null);
                out.add(m);
                if (out.size() >= 200) return out;
            }
        }
        return out;
    }

    private static boolean validOn(Doc c, LocalDate day) {
        try {
            if (LocalDate.parse(Data.str(c.data(), "validFrom")).isAfter(day)) return false;
            return Data.str(c.data(), "validTo") == null || !LocalDate.parse(Data.str(c.data(), "validTo")).isBefore(day);
        } catch (DateTimeParseException e) { return false; }
    }

    // ---- cart -> requisition ----------------------------------------------------------------------------------------------------------------

    private record Priced(String catalogue, String vendor, String sku, String material, String uom, long price, String currency, BigDecimal qty, Long lead) {}

    /** A draft purchase requisition from catalogue items: price, unit and material come from the catalogue (nothing is keyed twice); the buyer's approval chain then applies as for any requisition. */
    @Transactional
    public Doc cartToRequisition(Cart cart, Principal by) {
        if (cart.items() == null || cart.items().isEmpty()) throw new PlatformException.Invalid("The cart is empty.");
        if (cart.plant() == null || !by.canAccess(Principal.SCOPE_PLANT, cart.plant())) throw new PlatformException.Forbidden("You have no access to plant " + cart.plant() + ".");
        List<String> errors = new ArrayList<>();
        List<Priced> items = new ArrayList<>();
        LocalDate today = LocalDate.now(clock);
        Map<String, Doc> cache = new LinkedHashMap<>();
        for (CartItem it : cart.items()) {
            String where = "Item " + it.sku() + ": ";
            if (it.qty() == null || it.qty().signum() <= 0) { errors.add(where + "quantity must be positive."); continue; }
            Doc c = cache.computeIfAbsent(String.valueOf(it.catalogue()), n -> { try { return engine.get("mm", MmMaterialsDocTypes.CATALOG, n, by); } catch (PlatformException e) { return null; } });
            if (c == null) { errors.add(where + "catalogue " + it.catalogue() + " not found."); continue; }
            if (!"ACTIVE".equals(c.status()) || !validOn(c, today)) { errors.add(where + "catalogue " + c.number() + " is not active today."); continue; }
            Map<String, Object> line = Data.lines(c.data()).stream().filter(l -> String.valueOf(it.sku()).equals(Data.str(l, "sku"))).findFirst().orElse(null);
            if (line == null) { errors.add(where + "not in catalogue " + c.number() + "."); continue; }
            if (line.get("material") == null) { errors.add(where + "is not mapped to a material in catalogue " + c.number() + "; master data must map it before it can be ordered."); continue; }
            items.add(new Priced(c.number(), Data.str(c.data(), "vendor"), it.sku(), Data.str(line, "material"), Data.str(line, "uom"), Data.lng(line, "unitPrice"), c.currency(), it.qty(), line.get("leadTimeDays") == null ? null : Data.lng(line, "leadTimeDays")));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return requisition(cart.companyCode(), cart.plant(), cart.note(), items, "e-catalogue", by);
    }

    private Doc requisition(String company, String plant, String note, List<Priced> items, String source, Principal by) {
        Set<String> currencies = new HashSet<>();
        items.forEach(i -> currencies.add(i.currency()));
        if (currencies.size() > 1) throw new PlatformException.Invalid("The items are priced in " + currencies + "; a requisition has one currency. Send one cart per currency.");
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Priced i : items) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("material", i.material()); l.put("qty", i.qty().stripTrailingZeros().scale() <= 0 ? (Object) i.qty().longValue() : i.qty().stripTrailingZeros()); l.put("uom", i.uom()); l.put("estimatedPrice", i.price());
            if (i.lead() != null) l.put("requiredDate", today.plusDays(i.lead()).toString());
            lines.add(l);
        }
        Set<String> vendors = new java.util.TreeSet<>(), cats = new java.util.TreeSet<>();
        items.forEach(i -> { vendors.add(i.vendor()); cats.add(i.catalogue()); });
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", company); h.put("plant", plant); h.put("docDate", today.toString()); h.put("currency", currencies.iterator().next()); h.put("requester", by.username());
        h.put("note", ((note == null || note.isBlank() ? "" : note.trim() + " | ") + "From " + source + " " + String.join(", ", cats) + " (vendor " + String.join(", ", vendors) + ")").trim());
        Doc pr = engine.create("mm", MmDocTypes.PR, h, lines, by);
        for (String c : cats) {
            Doc cd = store().find(MmMaterialsDocTypes.CATALOG, c).orElse(null);
            if (cd != null) engine.follow(cd, "MM_PR", pr.number(), company, by.username());
        }
        return pr;
    }

    // ---- punch-out ----------------------------------------------------------------------------------------------------------------------------

    private PunchOutProvider provider(Doc setup) {
        String id = Data.str(setup.data(), "provider") == null ? config.string(MmMaterialsConfigKeys.PUNCHOUT_PROVIDER, null) : Data.str(setup.data(), "provider");
        return providers.stream().filter(p -> p.id().equalsIgnoreCase(id)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No punch-out provider '" + id + "' is installed."));
    }

    /** Opens a punch-out session at the vendor described by a setup and returns the document and the URL to send the buyer to. */
    @Transactional
    public Map<String, Object> punchOutStart(String setupCode, String companyCode, String plant, Principal by) {
        Doc setup = store().find("ref." + MmMaterialsDocTypes.PUNCHOUT_VENDOR, setupCode).filter(s -> "ACTIVE".equals(s.status())).orElseThrow(() -> new PlatformException.Invalid("Punch-out setup " + setupCode + " does not exist or is switched off."));
        if (plant == null || !by.canAccess(Principal.SCOPE_PLANT, plant)) throw new PlatformException.Forbidden("You have no access to plant " + plant + ".");
        PunchOutProvider p = provider(setup);
        String ref = java.util.UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        PunchOutProvider.Session s;
        try { s = p.start(new PunchOutProvider.Setup(Data.str(setup.data(), "vendor"), Data.str(setup.data(), "endpoint"), Data.str(setup.data(), "buyerIdentity"), ref)); }
        catch (RuntimeException e) { throw new PlatformException.Invalid("The punch-out provider " + p.id() + " failed: " + e.getMessage()); }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("vendor", Data.str(setup.data(), "vendor")); h.put("companyCode", companyCode); h.put("plant", plant); h.put("setup", setupCode);
        Doc d = engine.create("mm", MmMaterialsDocTypes.PUNCHOUT, h, null, by);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("provider", p.id()); m.put("sessionRef", s.sessionRef()); m.put("url", s.url());
        stores.of("mm").update(d.withData(m));
        return Data.mapOf("session", d.number(), "sessionRef", s.sessionRef(), "url", s.url(), "provider", p.id());
    }

    /** The supplier returns the cart: lines are matched to the vendor's active catalogue items by article number (for the material), priced as the supplier quoted, and become a draft requisition. */
    @Transactional
    public Doc punchOutReturn(String session, String payload, Principal by) {
        Doc s = engine.get("mm", MmMaterialsDocTypes.PUNCHOUT, session, by);
        if (!"STARTED".equals(s.status())) throw new PlatformException.Conflict("Punch-out session " + s.number() + " is " + s.status() + ".");
        Doc setup = store().find("ref." + MmMaterialsDocTypes.PUNCHOUT_VENDOR, Data.str(s.data(), "setup")).orElseThrow(() -> new PlatformException.Invalid("The punch-out setup no longer exists."));
        List<PunchOutProvider.CartLine> cart;
        try { cart = provider(setup).parseReturn(payload); } catch (IllegalArgumentException e) { throw new PlatformException.Invalid("The returned cart is not valid: " + e.getMessage()); }
        if (cart.isEmpty()) throw new PlatformException.Invalid("The returned cart is empty.");
        String vendor = Data.str(s.data(), "vendor");
        Map<String, Map<String, Object>> mapped = new LinkedHashMap<>();
        Map<String, String> catOf = new LinkedHashMap<>();
        for (Doc c : engine.list("mm", MmMaterialsDocTypes.CATALOG, RecordStore.Query.of(MmMaterialsDocTypes.CATALOG).status("ACTIVE").limit(1000), by)) {
            if (!vendor.equals(Data.str(c.data(), "vendor"))) continue;
            for (Map<String, Object> l : Data.lines(c.data())) if (l.get("material") != null) { mapped.putIfAbsent(Data.str(l, "sku"), l); catOf.putIfAbsent(Data.str(l, "sku"), c.number()); }
        }
        List<String> errors = new ArrayList<>();
        List<Priced> items = new ArrayList<>();
        for (PunchOutProvider.CartLine l : cart) {
            Map<String, Object> cl = mapped.get(l.sku());
            if (cl == null) { errors.add("Item " + l.sku() + ": no material is mapped for this article number in the vendor's active catalogues."); continue; }
            if (l.qty() == null || l.qty().signum() <= 0) { errors.add("Item " + l.sku() + ": quantity must be positive."); continue; }
            items.add(new Priced(catOf.get(l.sku()), vendor, l.sku(), Data.str(cl, "material"), l.uom() == null ? Data.str(cl, "uom") : l.uom(), l.unitPrice(), l.currency(), l.qty(), null));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc pr = requisition(Data.str(s.data(), "companyCode"), Data.str(s.data(), "plant"), "Punch-out " + s.number(), items, "punch-out", by);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("payload", payload); p.put("requisition", pr.number());
        engine.transition("mm", MmMaterialsDocTypes.PUNCHOUT, s.number(), "return", p, by);
        engine.follow(s, "MM_PR", pr.number(), Data.str(s.data(), "companyCode"), by.username());
        return pr;
    }
}
