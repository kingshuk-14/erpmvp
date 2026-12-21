package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the translation tables (PLATFORM-083/084) as one bundle per language: the language with its region (hi-IN) overrides the plain language (hi). Missing text is simply absent: the screen falls back to its own. */
@Service
public class TranslationService {
    private static final Pattern LANG = Pattern.compile("[a-z]{2}(-[A-Z]{2})?");
    private static final class T { static final String MODULE = "iam", UI_TEXT = "UI_TEXT", MASTER_TEXT = "MASTER_TEXT"; }   // same names as records.api.TranslationTypes (iam may not depend on records)
    private final RecordStores stores;

    public TranslationService(RecordStores stores) { this.stores = stores; }

    private RecordStore store() { return stores.of(T.MODULE); }

    @Transactional(readOnly = true)
    public Map<String, Object> bundle(String language) {
        if (language == null || !LANG.matcher(language).matches()) throw new PlatformException.Invalid("Language must look like hi or hi-IN.");
        String base = language.substring(0, 2);
        Map<String, String> ui = new LinkedHashMap<>(), master = new LinkedHashMap<>();
        for (String pass : new String[] {base, language}) {
            for (Doc d : store().list(RecordStore.Query.of("ref." + T.UI_TEXT).status("ACTIVE").limit(20000))) if (pass.equals(Data.str(d.data(), "language"))) ui.put(Data.str(d.data(), "key"), Data.str(d.data(), "text"));
            for (Doc d : store().list(RecordStore.Query.of("ref." + T.MASTER_TEXT).status("ACTIVE").limit(20000))) if (pass.equals(Data.str(d.data(), "language"))) master.put(Data.str(d.data(), "kind") + "|" + Data.str(d.data(), "recordCode"), Data.str(d.data(), "text"));
        }
        return Data.mapOf("language", language, "ui", ui, "master", master);
    }

    /** Languages that have at least one text, plus English (the screens' own language). */
    @Transactional(readOnly = true)
    public java.util.List<String> languages() {
        TreeSet<String> out = new TreeSet<>();
        out.add("en");
        for (String kind : new String[] {T.UI_TEXT, T.MASTER_TEXT})
            for (Doc d : store().list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(20000))) { String l = Data.str(d.data(), "language"); if (l != null && LANG.matcher(l).matches()) out.add(l); }
        return new java.util.ArrayList<>(out);
    }
}
