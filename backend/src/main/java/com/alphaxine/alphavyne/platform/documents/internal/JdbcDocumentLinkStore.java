package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDocumentLinkStore implements DocumentLinkStore {
    static final String Q_INSERT = "INSERT INTO documents.document_link (source_type, source_id, target_type, target_id, kind, "
            + "company_code, created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT ON CONSTRAINT document_link_unique DO NOTHING";
    static final String Q_TOUCHING = "SELECT source_type, source_id, target_type, target_id, kind, company_code, created_by "
            + "FROM documents.document_link WHERE (source_type = ? AND source_id = ?) OR (target_type = ? AND target_id = ?) ORDER BY id";

    private final JdbcTemplate jdbc;

    JdbcDocumentLinkStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public boolean insert(DocumentLinks.Link l, Instant at) {
        return jdbc.update(Q_INSERT, l.source().type(), l.source().id(), l.target().type(), l.target().id(), l.kind().name(),
                l.companyCode(), OffsetDateTime.ofInstant(at, ZoneOffset.UTC), l.createdBy()) == 1;
    }

    @Override
    public List<DocumentLinks.Link> touching(DocumentRef r) {
        return jdbc.query(Q_TOUCHING, (rs, n) -> new DocumentLinks.Link(
                new DocumentRef(rs.getString("source_type"), rs.getString("source_id")),
                new DocumentRef(rs.getString("target_type"), rs.getString("target_id")),
                DocumentLinks.Kind.valueOf(rs.getString("kind")), rs.getString("company_code"), rs.getString("created_by")),
                r.type(), r.id(), r.type(), r.id());
    }
}
