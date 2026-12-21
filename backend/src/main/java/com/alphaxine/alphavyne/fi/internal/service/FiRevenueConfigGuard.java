package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiRevenue;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.config.api.ConfigChangeGuard;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * A-1301: the recognition switch refuses to turn on until the chartered accountant's signature is recorded, and the signature cannot be withdrawn while recognition is on. Checked when the
 * draft is saved and again at activation (the console shows the reasons). The posting code checks the same facts at run time ({@link #signedProblems}), so a value set around the console is refused too.
 */
@Component
public class FiRevenueConfigGuard implements ConfigChangeGuard {
    public static List<String> signedProblems(ConfigApi cfg, String scope) { return FiRevenue.signedProblems(cfg, scope); }

    private static boolean blank(String s) { return FiRevenue.blank(s); }

    @Override
    public List<String> check(String key, String scope, Object value, ConfigApi cur) {
        boolean on = Boolean.TRUE.equals(value);
        switch (key) {
            case FiRevenue.CFG_ENABLED -> {
                if (!on) return List.of();
                List<String> p = new ArrayList<>(signedProblems(cur, scope));
                if (!p.isEmpty()) p.add(0, "Revenue recognition cannot be switched on yet.");
                return p;
            }
            case FiRevenue.CFG_WIP_ENABLED -> {
                if (on && !cur.bool(FiRevenue.CFG_ENABLED, scope)) return List.of("Contract WIP needs " + FiRevenue.CFG_ENABLED + " to be on first.");
                return List.of();
            }
            case FiRevenue.CFG_METHOD_SIGNED -> {
                if (on) { List<String> p = new ArrayList<>(); if (blank(cur.string(FiRevenue.CFG_SIGNER, scope))) p.add("Record the signer (" + FiRevenue.CFG_SIGNER + ") before the method can be marked signed."); if (blank(cur.string(FiRevenue.CFG_SIGNED_ON, scope))) p.add("Record the signing date (" + FiRevenue.CFG_SIGNED_ON + ") before the method can be marked signed."); return p; }
                if (cur.bool(FiRevenue.CFG_ENABLED, scope)) return List.of("The signature cannot be withdrawn while revenue recognition is on: switch " + FiRevenue.CFG_ENABLED + " off first.");
                return List.of();
            }
            case FiRevenue.CFG_SIGNER, FiRevenue.CFG_SIGNED_ON -> {
                if (cur.bool(FiRevenue.CFG_ENABLED, scope) && (value == null || blank(String.valueOf(value)))) return List.of("The signer and the signing date cannot be cleared while revenue recognition is on.");
                return List.of();
            }
            default -> { return List.of(); }
        }
    }
}
