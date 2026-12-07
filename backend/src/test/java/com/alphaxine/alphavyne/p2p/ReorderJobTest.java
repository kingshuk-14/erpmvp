package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.ReorderJob;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import org.junit.jupiter.api.Test;

/** The scheduled reorder job: draft requisitions only, idempotent (open requisitions count towards the position), runs under a service principal with mm.pr.create only. */
class ReorderJobTest {
    @Test void jobCreatesOneDraftRequisitionAndIsIdempotent() {
        P2pEnv e = new P2pEnv();
        Doc s = e.setup(e.steel, "RM", null, null);
        e.engine.update("mm", MmDocTypes.MATPLANT, s.number(), InventoryDepthTest.editable(s, "reorderPoint", 100, "reorderQty", 250), null, null, e.buyer);
        new InventoryDepthTest().receive(e, e.steel, 40, 5_000, null, null, null);
        ReorderJob job = new ReorderJob(e.insights);
        assertEquals("mm-reorder", job.name());
        job.run();
        long drafts = e.records.of("mm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.PR).limit(100)).stream().filter(d -> "DRAFT".equals(d.status())).count();
        assertEquals(1, drafts);
        job.run();
        job.run();
        assertEquals(1, e.records.of("mm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.PR).limit(100)).size(), "no duplicate requisitions on later runs");
    }

    @Test void jobDoesNothingWhenNoMaterialIsBelowItsReorderPoint() {
        P2pEnv e = new P2pEnv();
        new ReorderJob(e.insights).run();
        assertEquals(0, e.records.of("mm").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(MmDocTypes.PR).limit(100)).size());
    }
}
