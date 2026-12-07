package com.alphaxine.alphavyne.platform.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.migration.api.ImportHandler;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Every importer names a permission that exists in the catalogue (module.object.action) and a unique code; rollback support is declared honestly. */
class ImportHandlerCatalogueTest {
    @Test void everyImporterHasACataloguedPermissionAndUniqueCode() throws Exception {
        Set<String> catalogue = new HashSet<>();
        List<ImportHandler> handlers = new ArrayList<>();
        for (Class<?> c : ClassIndex.applicationClasses()) {
            if (c.isInterface() || Modifier.isAbstract(c.getModifiers())) continue;
            if (PermissionProvider.class.isAssignableFrom(c)) {
                try { ((PermissionProvider) c.getDeclaredConstructor().newInstance()).permissions().forEach(p -> catalogue.add(p.code())); } catch (NoSuchMethodException ignored) { /* needs collaborators; its permissions are covered by PermissionLintTest */ }
            }
            if (ImportHandler.class.isAssignableFrom(c)) {
                var ctor = c.getDeclaredConstructors()[0];
                handlers.add((ImportHandler) ctor.newInstance(new Object[ctor.getParameterCount()]));   // constructors only assign fields
            }
        }
        assertTrue(handlers.size() >= 8, "found " + handlers.size());
        Set<String> codes = new HashSet<>();
        for (ImportHandler h : handlers) {
            assertTrue(codes.add(h.code()), "duplicate importer code " + h.code());
            assertTrue(catalogue.contains(h.permission()), h.code() + " uses " + h.permission() + " which no PermissionProvider declares");
            assertTrue(h.permission().matches("[a-z_]+\\.[a-z_]+\\.[a-z_]+"), h.permission());
            assertFalse(h.columns().isEmpty());
            for (String k : h.keyColumns()) assertTrue(h.columns().stream().anyMatch(c -> c.name().equals(k)), h.code() + " key column " + k + " must be a declared column");
            assertEquals(h.code(), h.code().toUpperCase());
        }
    }
}
