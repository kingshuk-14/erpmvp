package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CSV import of master data with validation and dry run. Dry run applies exactly the checks of the create path (same validators) and writes
 * nothing. A real run is all-or-nothing: if any row fails validation nothing is created.
 * Business partners: kind,name,taxId,country,email,phone,city,address,roles (roles separated by |).
 * Materials: description,materialType,baseUom.
 */
@Service
public class ImportService {
    public static final int MAX_ROWS = 2000;
    public record RowResult(int row, boolean ok, List<String> errors, String created) {}
    public record Report(String entity, boolean dryRun, int rows, int valid, int invalid, int created, List<RowResult> results) {}

    private final MasterDataService service;

    public ImportService(MasterDataService service) { this.service = service; }

    /** RFC 4180 subset: quoted fields, doubled quotes, commas, CR/LF inside quotes. */
    static List<List<String>> parse(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean q = false, any = false;
        String s = csv.startsWith("﻿") ? csv.substring(1) : csv;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q) {
                if (c == '"') { if (i + 1 < s.length() && s.charAt(i + 1) == '"') { f.append('"'); i++; } else q = false; }
                else f.append(c);
            } else if (c == '"') { q = true; any = true; }
            else if (c == ',') { cur.add(f.toString()); f.setLength(0); any = true; }
            else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') i++;
                if (any || f.length() > 0 || !cur.isEmpty()) { cur.add(f.toString()); rows.add(cur); }
                cur = new ArrayList<>(); f.setLength(0); any = false;
            } else { f.append(c); any = true; }
        }
        if (q) throw new PlatformException.BadRequest("The CSV has an unterminated quoted field.");
        if (any || f.length() > 0 || !cur.isEmpty()) { cur.add(f.toString()); rows.add(cur); }
        return rows;
    }

    @Transactional
    public Report run(String entity, String csv, boolean dryRun, String actor) {
        if (csv == null || csv.isBlank()) throw new PlatformException.BadRequest("The CSV is empty.");
        String e = entity == null ? "" : entity.toUpperCase(Locale.ROOT);
        if (!e.equals("BUSINESS_PARTNER") && !e.equals("MATERIAL")) throw new PlatformException.BadRequest("Entity must be BUSINESS_PARTNER or MATERIAL.");
        List<List<String>> rows = parse(csv);
        if (rows.size() < 2) throw new PlatformException.BadRequest("The CSV needs a header row and at least one data row.");
        if (rows.size() - 1 > MAX_ROWS) throw new PlatformException.BadRequest("At most " + MAX_ROWS + " rows per import.");
        List<String> header = rows.get(0).stream().map(h -> h.trim()).toList();
        List<String> allowed = e.equals("MATERIAL") ? List.of("description", "materialType", "baseUom")
                : List.of("kind", "name", "taxId", "country", "email", "phone", "city", "address", "roles");
        List<String> bad = header.stream().filter(h -> !allowed.contains(h)).toList();
        if (!bad.isEmpty()) throw new PlatformException.BadRequest("Unknown column(s): " + bad + ". Allowed: " + allowed);
        if (new HashSet<>(header).size() != header.size()) throw new PlatformException.BadRequest("Duplicate column in the header.");
        List<RowResult> results = new ArrayList<>();
        List<Object> requests = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> cells = rows.get(r);
            Map<String, String> m = new HashMap<>();
            for (int c = 0; c < header.size(); c++) m.put(header.get(c), c < cells.size() ? cells.get(c).trim() : "");
            List<String> errors = new ArrayList<>();
            if (cells.size() > header.size()) errors.add("More cells than header columns.");
            Object req;
            try {
                if (e.equals("MATERIAL")) {
                    MasterDataService.MaterialRequest q = new MasterDataService.MaterialRequest(m.get("description"), m.get("materialType"), m.get("baseUom"), null, null);
                    service.checkNewMaterial(q);
                    String key = ("M|" + q.description() + "|" + q.materialType() + "|" + q.baseUom()).toLowerCase(Locale.ROOT);
                    if (!seen.add(key)) errors.add("Duplicate of an earlier row in this file.");
                    req = q;
                } else {
                    List<String> roles = m.getOrDefault("roles", "").isBlank() ? List.of() : Arrays.stream(m.get("roles").split("\\|")).map(String::trim).toList();
                    MasterDataService.PartnerRequest q = new MasterDataService.PartnerRequest(m.getOrDefault("kind", ""), m.getOrDefault("name", ""), nz(m.get("taxId")),
                            nz(m.get("country")), nz(m.get("email")), nz(m.get("phone")), nz(m.get("city")), nz(m.get("address")), roles, null, null);
                    service.checkPartner(q, null);
                    String key = ("P|" + q.name() + "|" + q.country() + "|" + q.taxId()).toLowerCase(Locale.ROOT);
                    if (!seen.add(key)) errors.add("Duplicate of an earlier row in this file.");
                    req = q;
                }
            } catch (PlatformException ex) {
                errors.addAll(ex.errors());
                req = null;
            }
            requests.add(errors.isEmpty() ? req : null);
            results.add(new RowResult(r, errors.isEmpty(), errors, null));
        }
        int invalid = (int) results.stream().filter(x -> !x.ok()).count();
        int created = 0;
        if (!dryRun && invalid == 0) {
            for (int i = 0; i < requests.size(); i++) {
                String number = requests.get(i) instanceof MasterDataService.MaterialRequest q ? service.createMaterial(q, actor).number()
                        : service.createPartner((MasterDataService.PartnerRequest) requests.get(i), actor).number();
                RowResult old = results.get(i);
                results.set(i, new RowResult(old.row(), true, List.of(), number));
                created++;
            }
        }
        return new Report(e, dryRun || invalid > 0, rows.size() - 1, results.size() - invalid, invalid, created, results);
    }

    private static String nz(String s) { return s == null || s.isBlank() ? null : s; }
}
