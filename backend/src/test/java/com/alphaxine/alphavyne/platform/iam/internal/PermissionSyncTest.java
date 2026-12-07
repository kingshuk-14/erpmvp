package com.alphaxine.alphavyne.platform.iam.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.iam.api.IamPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryIamStore;
import java.util.List;
import org.junit.jupiter.api.Test;

class PermissionSyncTest {
    @Test void permissionCodesMustBeModuleObjectAction() {
        for (String bad : new String[] {"fi", "fi.journal", "Fi.journal.post", "fi.journal.post.x", "fi..post", ""}) {
            assertThrows(IllegalArgumentException.class, () -> new PermissionDef(bad, "x"), bad);
        }
        PermissionDef d = new PermissionDef("fi.journal.post", "x");
        assertEquals("fi", d.module());
        assertEquals("journal", d.object());
        assertEquals("post", d.action());
    }

    @Test void aPermissionDeclaredByTwoModulesIsAStartupError() {
        PermissionProvider a = () -> List.of(new PermissionDef("x.y.z", "a"));
        PermissionProvider b = () -> List.of(new PermissionDef("x.y.z", "b"));
        assertThrows(IllegalStateException.class, () -> new PermissionSync(new InMemoryIamStore(), List.of(a, b)).sync());
    }

    @Test void syncPublishesCatalogueAndGivesAdminEverything() {
        InMemoryIamStore store = new InMemoryIamStore();
        new PermissionSync(store, List.of(new IamPermissions())).sync();
        assertEquals(13, store.permissions().size());
        assertEquals(13, store.rolePermissions().get("ADMIN").size());
        assertTrue(store.role("ADMIN").orElseThrow().system());
    }
}
