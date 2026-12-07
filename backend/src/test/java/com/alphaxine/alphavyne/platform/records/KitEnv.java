package com.alphaxine.alphavyne.platform.records;

import com.alphaxine.alphavyne.platform.documents.internal.DocumentLinkService;
import com.alphaxine.alphavyne.platform.events.internal.OutboxService;
import com.alphaxine.alphavyne.platform.events.api.EventSubscriber;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataService;
import com.alphaxine.alphavyne.platform.numbering.internal.NumberingService;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.internal.DocEngineImpl;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryDocumentLinkStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryMasterDataStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryNumberRangeStore;
import com.alphaxine.alphavyne.platform.testsupport.InMemoryRecordStores;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.platform.workflow.api.WorkflowPermissions;
import com.alphaxine.alphavyne.platform.workflow.internal.ApprovalDecisionService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The platform kit (records, workflow, events) wired over in-memory stores, with one test document type "tst.ORDER". */
public class KitEnv {
    public static final class FakeOrg implements OrgDirectory {
        @Override public boolean companyCodeExists(String code) { return code.equals("1000") || code.equals("2000"); }
        @Override public Optional<String> companyCurrency(String code) { return Optional.of("INR"); }
        @Override public boolean plantExists(String code) { return code.startsWith("10"); }
    }

    /** tst.ORDER: DRAFT -> (release, needs approval) RELEASED -> (close) CLOSED; cancel from DRAFT. */
    public static class TstTypes implements DocTypeProvider {
        @Override public List<DocType> docTypes() {
            return List.of(DocType.of("tst", "ORDER", "Test order").prefix("TO")
                    .statuses("DRAFT", "RELEASED", "CLOSED", "CANCELLED").editable("DRAFT")
                    .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("docDate", "Date", Type.DATE, true))
                    .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("vendor", "Vendor", Type.PARTNER, true))
                    .field(new Field("plant", "Plant", Type.PLANT, false)).field(new Field("note", "Note", Type.TEXT, false))
                    .field(Field.enumOf("priority", "Priority", false, "LOW", "HIGH")).field(Field.ref("category", "Category", false, "CATEGORY"))
                    .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("price", "Price", Type.MONEY, true))
                    .amount("sum:price").partner("vendor", "VENDOR").plant("plant")
                    .transition(new DocType.Transition("release", "Release", List.of("DRAFT"), "RELEASED", "tst.order.release", true, List.of()))
                    .transition(new DocType.Transition("close", "Close", List.of("RELEASED"), "CLOSED", "tst.order.close", false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                    .transition("cancel", "Cancel", new String[] {"DRAFT"}, "CANCELLED", "tst.order.cancel").build());
        }
        @Override public List<RefKind> refKinds() {
            return List.of(new RefKind("tst", "CATEGORY", "Order categories", List.of(new Field("name", "Name", Type.TEXT, true)), "config"));
        }
    }

    public static class TstPerms implements PermissionProvider {
        @Override public List<com.alphaxine.alphavyne.platform.security.PermissionDef> permissions() { return RecordPermissions.forModule(new TstTypes()); }
    }

    public final Clock clock = Clock.fixed(Instant.parse("2026-11-19T09:30:00Z"), ZoneOffset.UTC);
    public final RecordingAudit audit = new RecordingAudit();
    public final InMemoryRecordStores records = new InMemoryRecordStores();
    public final NumberingService numbering = new NumberingService(new InMemoryNumberRangeStore(), audit);
    public final MasterDataService md = new MasterDataService(new InMemoryMasterDataStore(), numbering, audit, clock);
    public final DocumentLinkService links = new DocumentLinkService(new InMemoryDocumentLinkStore(), clock);
    public final List<EventSubscriber> subscribers = new ArrayList<>();
    public final OutboxService outbox = new OutboxService(records, subscribers, clock);
    public final List<PermissionProvider> perms = List.of(new TstPerms(), new WorkflowPermissions(), new RecordPermissions());
    public final WorkflowService workflow = new WorkflowService(records, numbering, audit, clock, perms);
    public final List<String> hookLog = new ArrayList<>();
    public final DocEngineImpl engine;
    public final ApprovalDecisionService decisions;
    public final ReferenceService refs;
    public String vendor, material;

    public KitEnv() {
        DocHook hook = new DocHook() {
            @Override public String module() { return "tst"; }
            @Override public String kind() { return "ORDER"; }
            @Override public com.alphaxine.alphavyne.platform.common.records.Doc onTransition(com.alphaxine.alphavyne.platform.common.records.Doc d, String action, Map<String, Object> params, Principal by) {
                hookLog.add(action + ":" + d.number());
                if ("close".equals(action) && "veto".equals(params.get("reason"))) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("closing vetoed");
                return d.put("lastAction", action);
            }
        };
        engine = new DocEngineImpl(List.of(new TstTypes()), List.of(hook), records, numbering, links, audit, workflow, outbox, md, new FakeOrg(), clock);
        decisions = new ApprovalDecisionService(workflow, List.of(engine), audit, clock);
        refs = new ReferenceService(List.of(new TstTypes()), records, engine, audit, clock);
        numbering.ensureRange("TST_ORDER", "*", 0, "TO-", 7, "test");
        numbering.ensureRange(WorkflowService.CHAIN_RANGE, "*", 0, "CH-", 6, "test");
        numbering.ensureRange(WorkflowService.REQUEST_RANGE, "*", 0, "AR-", 8, "test");
        vendor = md.createPartner(new MasterDataService.PartnerRequest("ORGANISATION", "Vendor Co (test)", null, "IN", null, null, null, null, List.of("VENDOR"), null, null), "test").number();
        material = md.createMaterial(new MasterDataService.MaterialRequest("Test material", "RAW", "KG", null, null), "test").number();
    }

    public static Principal user(String name, String... perms) {
        return new Principal("id-" + name, name, name, Set.of(perms), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
    }

    public static Principal userScoped(String name, Set<String> companies, String... perms) {
        return new Principal("id-" + name, name, name, Set.of(perms), Map.of("COMPANY_CODE", companies, "PLANT", Set.of("*")));
    }

    public Map<String, Object> header() {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("docDate", "2026-11-19"); h.put("currency", "INR"); h.put("vendor", vendor); h.put("note", "n");
        return h;
    }

    public List<Map<String, Object>> lines(long price) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", material); l.put("qty", 2L); l.put("price", price);
        return List.of(l);
    }
}
