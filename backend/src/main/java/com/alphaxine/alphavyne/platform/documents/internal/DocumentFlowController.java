package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.documents.api.DocumentLinks;
import com.alphaxine.alphavyne.platform.documents.api.DocumentPermissions;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only flow viewer API. Links that belong to a company code the caller may not access are left out. */
@RestController
@RequestMapping("/api/documents")
public class DocumentFlowController {
    public record LinkView(String sourceType, String sourceId, String targetType, String targetId, String kind, String companyCode) {}

    public record FlowView(String type, String id, List<LinkView> links, List<String> nodes) {}

    private final DocumentLinks links;

    public DocumentFlowController(DocumentLinks links) { this.links = links; }

    @GetMapping("/flow")
    @RequirePermission(DocumentPermissions.FLOW_READ)
    public FlowView flow(@RequestParam(name = "type") String type, @RequestParam(name = "id") String id) {
        if (type == null || type.isBlank() || id == null || id.isBlank()) throw new PlatformException.BadRequest("type and id are required.");
        Principal who = CurrentUser.require();
        List<LinkView> visible = links.flow(new DocumentRef(type, id), 200).stream()
                .filter(l -> l.companyCode() == null || who.canAccess(Principal.SCOPE_COMPANY_CODE, l.companyCode()))
                .map(l -> new LinkView(l.source().type(), l.source().id(), l.target().type(), l.target().id(), l.kind().name(), l.companyCode()))
                .toList();
        Set<String> nodes = new LinkedHashSet<>();
        nodes.add(type + ":" + id);
        for (LinkView l : visible) { nodes.add(l.sourceType() + ":" + l.sourceId()); nodes.add(l.targetType() + ":" + l.targetId()); }
        return new FlowView(type, id, visible, List.copyOf(nodes));
    }
}
