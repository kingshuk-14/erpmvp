package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiPermissions;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingPreview;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.domain.DeterminationRule;
import com.alphaxine.alphavyne.fi.internal.domain.PostingEvent;
import com.alphaxine.alphavyne.fi.internal.service.DeterminationService;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin Console: business events, account-determination rules and the posting simulator. */
@RestController
@RequestMapping("/api/finance/determination")
public class DeterminationController {
    public record EventView(String code, String description, boolean active, boolean postable, List<PostingEvent.EventLine> lines, List<String> accountKeys) {}

    public record RuleChange(String accountCode, String description, Boolean active) {}

    public record SimulationItem(String component, Long amount, Map<String, String> dimensions) {}

    public record SimulationRequest(String businessEvent, String companyCode, LocalDate postingDate, String currency, String partnerId,
                                    Map<String, String> dimensions, List<SimulationItem> items) {}

    private final DeterminationService service;
    private final PostingApi posting;

    public DeterminationController(DeterminationService service, PostingApi posting) {
        this.service = service;
        this.posting = posting;
    }

    @GetMapping("/events")
    @RequirePermission(FiPermissions.DETERMINATION_READ)
    public List<EventView> events() {
        return service.events().stream().map(e -> new EventView(e.code(), e.description(), e.active(), e.postable(), e.lines(), service.keysOf(e))).toList();
    }

    @GetMapping("/rules")
    @RequirePermission(FiPermissions.DETERMINATION_READ)
    public List<DeterminationRule> rules(@RequestParam(name = "event", required = false) String event) {
        return service.rules(event);
    }

    @PostMapping("/rules")
    @RequirePermission(FiPermissions.DETERMINATION_UPDATE)
    @ResponseStatus(HttpStatus.CREATED)
    public DeterminationRule createRule(@RequestBody DeterminationService.RuleRequest req) {
        return service.createRule(req, CurrentUser.username());
    }

    @PutMapping("/rules/{id}")
    @RequirePermission(FiPermissions.DETERMINATION_UPDATE)
    public DeterminationRule updateRule(@PathVariable("id") long id, @RequestBody RuleChange req) {
        return service.updateRule(id, req.accountCode(), req.description(), req.active(), CurrentUser.username());
    }

    /** Dry run of a posting: shows the accounts the rules would pick and every problem, writes nothing. */
    @PostMapping("/simulate")
    @RequirePermission(FiPermissions.DETERMINATION_SIMULATE)
    public PostingPreview simulate(@RequestBody SimulationRequest req) {
        CompanyScope.require(req.companyCode());
        List<PostingRequest.Item> items = new ArrayList<>();
        if (req.items() != null) {
            for (SimulationItem i : req.items()) {
                items.add(new PostingRequest.Item(i == null ? null : i.component(), i == null || i.amount() == null ? 0 : i.amount(),
                        i == null || i.dimensions() == null ? Map.of() : i.dimensions(), null));
            }
        }
        return posting.simulate(new PostingRequest(req.businessEvent(), req.companyCode(), req.postingDate(), req.currency(), "simulator", "SIMULATION",
                "sim", req.partnerId(), null, null, req.dimensions() == null ? Map.of() : req.dimensions(), items, List.of(), CurrentUser.username()));
    }
}
