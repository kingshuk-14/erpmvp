package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.service.DocumentControlService;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLM-010 document control and PLM-001 vault over the real services (in-memory stores): revisions, exchange-format adapters, markups, e-signature release (direct and through the approval workflow). */
class PlmDocumentTest {
    final ErpEnv e = ErpEnv.inMemory();
    final DocumentControlService docs = e.plmDepth.documents;

    Doc newDoc(String docClass) { return e.create("plm", PlmDocTypes.DOCUMENT, ErpEnv.m("title", "Bracket drawing (test)", "docClass", docClass), List.of()); }

    Doc rev(Doc d, String file, String content) { return e.engine.transition("plm", PlmDocTypes.DOCUMENT, d.number(), "add_revision", ErpEnv.m("fileName", file, "encoding", "TEXT", "content", content), e.user); }

    @SuppressWarnings("unchecked") static List<Map<String, Object>> revs(Doc d) { return (List<Map<String, Object>>) d.data().get("revisions"); }

    @Test void stepMetadataIsExtractedAndNonStepContentIsRefused() {
        Doc d = rev(newDoc("MODEL"), "BRKT001.stp", CadSamples.step("BRKT001", 5));
        Map<String, Object> r = revs(d).get(0);
        assertEquals("STEP", r.get("format"));
        @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) r.get("metadata");
        assertEquals("TestCAD 9", m.get("originatingSystem"));
        assertEquals("Test Author", m.get("author"));
        assertTrue(String.valueOf(m.get("schema")).startsWith("AUTOMOTIVE_DESIGN"));
        assertEquals(8L, m.get("entityCount"));
        assertEquals(1L, m.get("productCount"));
        assertEquals("NOT_CONFIGURED", r.get("preview"), "the stub converter says so instead of faking a preview");
        assertThrows(PlatformException.Invalid.class, () -> rev(newDoc("MODEL"), "x.stp", "hello world"), "not a STEP file");
        assertThrows(PlatformException.Invalid.class, () -> rev(newDoc("MODEL"), "x.stp", CadSamples.step("A", 1).replace("END-ISO-10303-21;", "")), "truncated STEP");
        assertThrows(PlatformException.Invalid.class, () -> rev(newDoc("MODEL"), "x.xyz", "abc"), "a model needs a known format");
        assertEquals("OTHER", revs(rev(newDoc("REPORT"), "notes.txt", "free text")).get(0).get("format"), "a plain document may be any file");
    }

    @Test void igesDxfPdfAndNativeFilesAreRecognised() {
        @SuppressWarnings("unchecked") Map<String, Object> ig = (Map<String, Object>) revs(rev(newDoc("DRAWING"), "BRKT001.igs", CadSamples.iges("BRKT001", 3))).get(0).get("metadata");
        assertEquals("BRKT001", ig.get("productId"));
        assertEquals("TestCD", ig.get("originatingSystem"));
        assertEquals("MM", ig.get("units"));
        assertEquals("Test Author", ig.get("author"));
        assertEquals(3L, ig.get("entityCount"));
        String bad = CadSamples.iges("BRKT001", 3).replaceFirst("D      6", "D      9");   // terminate counts no longer match
        assertTrue(CadSamples.iges("BRKT001", 3).contains("D      6"));
        assertThrows(PlatformException.Invalid.class, () -> rev(newDoc("DRAWING"), "b.igs", bad.replace("P      3", "P      4")));
        @SuppressWarnings("unchecked") Map<String, Object> dx = (Map<String, Object>) revs(rev(newDoc("DRAWING"), "plan.dxf", CadSamples.dxf(4, "OUTLINE"))).get(0).get("metadata");
        assertEquals("AC1027", dx.get("version"));
        assertEquals(5L, dx.get("entityCount"));
        assertEquals(List.of("OUTLINE"), dx.get("layers"));
        assertEquals(4L, ((Map<?, ?>) dx.get("entityTypes")).get("LINE"));
        assertThrows(PlatformException.Invalid.class, () -> rev(newDoc("DRAWING"), "cut.dxf", CadSamples.dxf(1, "L").replace("0\nEOF\n", "")));
        @SuppressWarnings("unchecked") Map<String, Object> pf = (Map<String, Object>) revs(rev(newDoc("SPECIFICATION"), "spec.pdf", CadSamples.pdf("Bracket spec", 3))).get(0).get("metadata");
        assertEquals(3L, pf.get("pages"));
        assertEquals("Bracket spec", pf.get("title"));
        assertEquals("1.7", pf.get("version"));
        Doc nat = e.engine.transition("plm", PlmDocTypes.DOCUMENT, newDoc("MODEL").number(), "add_revision", ErpEnv.m("fileName", "housing.SLDPRT", "encoding", "BASE64", "content", Base64.getEncoder().encodeToString(new byte[] {1, 2, 3, 4})), e.user);
        assertEquals("NATIVE_CAD", revs(nat).get(0).get("format"));
        assertEquals(true, ((Map<?, ?>) revs(nat).get(0).get("metadata")).get("opaque"));
    }

    @Test void revisionHistoryCompareAndContentIntegrity() {
        Doc d = rev(newDoc("MODEL"), "p.stp", CadSamples.step("P1", 2));
        d = rev(d, "p.stp", CadSamples.step("P1", 6));
        assertEquals(List.of("A", "B"), revs(d).stream().map(r -> r.get("rev")).toList());
        assertEquals("SUPERSEDED", revs(d).get(0).get("status"));
        Doc same = d;
        assertThrows(PlatformException.Invalid.class, () -> rev(same, "p.stp", CadSamples.step("P1", 6)), "identical to the latest revision");
        Map<String, Object> cmp = docs.compare(d, "A", "B");
        assertEquals(false, cmp.get("sameContent"));
        assertTrue(((List<?>) cmp.get("metadataChanges")).toString().contains("entityCount"));
        assertEquals(4L, cmp.get("linesAdded"));
        assertEquals(0L, cmp.get("linesRemoved"));
        Map<String, Object> c = docs.content(d, "A");
        assertEquals(CadSamples.step("P1", 2).strip(), new String(Base64.getDecoder().decode((String) c.get("content")), java.nio.charset.StandardCharsets.UTF_8), "text params are trimmed by the engine; BASE64 is byte-exact");
        assertThrows(PlatformException.Invalid.class, () -> docs.content(same, "Z"));
        // the stored bytes are tampered with: the integrity check refuses to serve them
        Doc blob = e.p.records().of("plm").find("BLOB", (String) revs(d).get(0).get("sha256")).orElseThrow();
        e.p.records().of("plm").update(blob.put("content", Base64.getEncoder().encodeToString("tampered".getBytes())));
        assertThrows(PlatformException.Conflict.class, () -> docs.content(same, "A"));
    }

    @Test void markupsBlockReleaseUntilResolvedAndMarkupsWorkOnReleasedDocuments() {
        Doc d = rev(newDoc("SPECIFICATION"), "s.pdf", CadSamples.pdf("S", 1));
        d = e.engine.transition("plm", PlmDocTypes.DOCUMENT, d.number(), "markup", ErpEnv.m("kind", "REDLINE", "page", 1L, "region", "section 2", "text", "Tolerance should be 0.05"), e.user);
        assertEquals("OPEN", ((List<Map<String, Object>>) d.data().get("markups")).get(0).get("status"));
        String n = d.number();
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "Approver"), e.approver), "open markup blocks release");
        d = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "resolve_markup", ErpEnv.m("markup", 1L, "decision", "ACCEPT", "comment", "will be in rev B"), e.approver);
        assertEquals("ACCEPTED", ((List<Map<String, Object>>) d.data().get("markups")).get(0).get("status"));
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "resolve_markup", ErpEnv.m("markup", 1L, "decision", "REJECT"), e.approver));
        d = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "A. Approver"), e.approver);
        assertEquals("RELEASED", d.status());
        d = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "markup_rel", ErpEnv.m("kind", "COMMENT", "text", "Field feedback on revision A"), e.user);
        assertEquals("RELEASED", d.status());
        assertEquals(2, ((List<?>) d.data().get("markups")).size());
    }

    @Test void releaseRecordsAClickToSignSignatureThatTheAuthorCannotGive() {
        Doc d = rev(newDoc("DRAWING"), "plan.dxf", CadSamples.dxf(2, "A"));
        String n = d.number();
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "Sales User"), e.user), "the author may not sign the release");
        Doc r = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "A. Approver", "comment", "checked"), e.approver);
        assertEquals("RELEASED", r.status());
        assertEquals("A", r.data().get("effectiveRev"));
        Map<String, Object> sig = ((List<Map<String, Object>>) r.data().get("signatures")).get(0);
        assertEquals("approver", sig.get("by"));
        assertEquals("CLICK_TO_SIGN", sig.get("kind"));
        assertEquals(64, ((String) sig.get("digest")).length());
        assertEquals(true, docs.verify(r).get("allValid"));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "revise", ErpEnv.m(), e.user), "a reason is required");
        // second cycle: revise, new revision, release; revision A becomes superseded and the effective revision moves on
        Doc cycle = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "revise", ErpEnv.m("reason", "Customer change"), e.user);
        assertEquals("DRAFT", cycle.status());
        assertEquals("A", cycle.data().get("effectiveRev"), "A stays effective until B is released");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "A. Approver"), e.approver), "nothing new to release");
        rev(cycle, "plan.dxf", CadSamples.dxf(3, "A"));
        Doc r2 = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "A. Approver"), e.approver);
        assertEquals("B", r2.data().get("effectiveRev"));
        assertEquals("SUPERSEDED", revs(r2).get(0).get("status"));
        assertEquals(2, ((List<?>) r2.data().get("signatures")).size());
        assertEquals(true, docs.verify(r2).get("allValid"));
        // editing the title of the draft after signing breaks the digest, which verification reports
        Doc again = e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "revise", ErpEnv.m("reason", "typo"), e.user);
        e.engine.update("plm", PlmDocTypes.DOCUMENT, n, ErpEnv.m("title", "Renamed drawing", "docClass", "DRAWING"), List.of(), again.version(), e.user);
        Map<String, Object> v = docs.verify(e.engine.get("plm", PlmDocTypes.DOCUMENT, n, e.user));
        assertEquals(false, v.get("allValid"));
        assertTrue(v.toString().contains("signed content differs"));
        assertEquals(List.of("ADD_REVISION", "RELEASE", "REVISE", "ADD_REVISION", "RELEASE", "REVISE"), ((List<Map<String, Object>>) e.engine.get("plm", PlmDocTypes.DOCUMENT, n, e.user).data().get("history")).stream().map(h -> h.get("event")).toList());
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("plm", PlmDocTypes.DOCUMENT, n, "release", ErpEnv.m("signerName", "x"), e.approver), "B is already effective");
    }

    @Test void signingRoutesThroughThePlatformWorkflowAndTheApproverIsTheSigner() {
        e.chain("plm.DOCUMENT", "workflow.approval.level1");
        Doc d = rev(newDoc("PROCEDURE"), "sop.pdf", CadSamples.pdf("SOP", 2));
        Doc waiting = e.engine.transition("plm", PlmDocTypes.DOCUMENT, d.number(), "release", ErpEnv.m("signerName", "Sales User"), e.user);
        assertEquals("IN_APPROVAL", waiting.status());
        assertTrue(((List<?>) waiting.data().get("signatures")).isEmpty(), "no signature until the chain completes");
        Doc done = e.approve("plm", PlmDocTypes.DOCUMENT, d.number());
        assertEquals("RELEASED", done.status());
        Map<String, Object> sig = ((List<Map<String, Object>>) done.data().get("signatures")).get(0);
        assertEquals("approver", sig.get("by"), "the approver who completes the chain is the signer");
        assertEquals("sales.user", sig.get("requestedBy"));
        assertFalse(done.data().containsKey("approval"));
    }
}
