package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.fi.InMemoryDeterminationStore;
import com.alphaxine.alphavyne.fi.InMemoryLedgerStore;
import com.alphaxine.alphavyne.fi.InMemoryMigrationReconStore;
import com.alphaxine.alphavyne.fi.InMemorySubledgerStore;
import com.alphaxine.alphavyne.fi.InMemoryTdsPositionStore;
import java.util.List;

/** One fresh set of in-memory stores for the stand-in harness (the Jdbc* repositories are excluded there). */
public final class InMemoryStores {
    private InMemoryStores() {}

    public static List<Object> all() {
        return List.of(new InMemoryLedgerStore(), new InMemoryMigrationReconStore(), new InMemoryAuditStore(), new InMemoryIamStore(), new InMemorySecurityStore(), new InMemoryAccessStore(), new InMemorySettingsStore(), new InMemoryPartnerChangeStore(), new InMemoryAiStore(), new InMemoryNumberRangeStore(),
                new InMemoryOrgStore(), new InMemoryMasterDataStore(), new InMemoryConfigStore(), new InMemorySubledgerStore(),
                new InMemoryDeterminationStore(), new InMemoryDocumentLinkStore(), new InMemoryRecordStores(), new InMemoryClusterLock(), new InMemoryMigrationStore(), new InMemoryTdsPositionStore(), new InMemoryMailStore());
    }
}
