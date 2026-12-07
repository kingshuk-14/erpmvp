package com.alphaxine.alphavyne.src.internal.web;

import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import com.alphaxine.alphavyne.src.api.SrcPermissions;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The supplier portal api: only the permissions {@code src.portal.*}, which no internal role holds; every row is the caller's own vendor's (see {@link PortalService}). */
@RestController
@RequestMapping("/api/src/portal")
public class PortalController {
    private final PortalService portal;

    public PortalController(PortalService portal) { this.portal = portal; }

    public record BidBody(Map<String, Object> header, List<Map<String, Object>> lines, boolean submit) {}
    public record AnswersBody(List<Map<String, Object>> answers, boolean submit) {}
    public record PriceBody(long price) {}
    public record AckBody(String response, String promisedDate, String note) {}
    public record ShipBody(String shipDate, String expectedArrival, String carrier, String trackingRef, List<Map<String, Object>> lines) {}
    public record InvoiceBody(String invoiceNumber, String invoiceDate, long amount, String note) {}
    public record QueryBody(String subject, String category, String relatedDoc, String text) {}
    public record ReplyBody(String text) {}
    public record DocBody(String docType, String reference, String issuedOn, String validTo) {}

    @GetMapping("/me")
    @RequirePermission(SrcPermissions.PORTAL_ACCESS)
    public Map<String, Object> me() { return portal.me(CurrentUser.require()); }

    @GetMapping("/events")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public List<Map<String, Object>> events() { return portal.events(CurrentUser.require()); }

    @GetMapping("/events/{number}")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Map<String, Object> event(@PathVariable("number") String number) { return portal.eventDetail(CurrentUser.require(), number); }

    @PostMapping("/events/{number}/bid")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Doc bid(@PathVariable("number") String number, @RequestBody BidBody b) { return portal.saveBid(CurrentUser.require(), number, b.header() == null ? Map.of() : b.header(), b.lines() == null ? List.of() : b.lines(), b.submit()); }

    @PostMapping("/events/{number}/bid/withdraw")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Doc withdraw(@PathVariable("number") String number) { return portal.withdrawBid(CurrentUser.require(), number); }

    @PostMapping("/events/{number}/answers")
    @RequirePermission(SrcPermissions.PORTAL_RFX)
    public Doc answers(@PathVariable("number") String number, @RequestBody AnswersBody b) { return portal.saveResponse(CurrentUser.require(), number, b.answers() == null ? List.of() : b.answers(), b.submit()); }

    @GetMapping("/auctions")
    @RequirePermission(SrcPermissions.PORTAL_AUCTION)
    public List<Map<String, Object>> auctions() { return portal.auctions(CurrentUser.require()); }

    @GetMapping("/auctions/{number}")
    @RequirePermission(SrcPermissions.PORTAL_AUCTION)
    public Map<String, Object> auction(@PathVariable("number") String number) { return portal.auction(CurrentUser.require(), number); }

    @PostMapping("/auctions/{number}/bid")
    @RequirePermission(SrcPermissions.PORTAL_AUCTION)
    public Map<String, Object> auctionBid(@PathVariable("number") String number, @RequestBody PriceBody b) { return portal.auctionBid(CurrentUser.require(), number, b.price()); }

    @GetMapping("/orders")
    @RequirePermission(SrcPermissions.PORTAL_ORDERS)
    public List<Map<String, Object>> orders() { return portal.orders(CurrentUser.require()); }

    @GetMapping("/orders/{po}")
    @RequirePermission(SrcPermissions.PORTAL_ORDERS)
    public Map<String, Object> order(@PathVariable("po") String po) { return portal.orderDetail(CurrentUser.require(), po); }

    @PostMapping("/orders/{po}/acknowledge")
    @RequirePermission(SrcPermissions.PORTAL_ORDERS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc acknowledge(@PathVariable("po") String po, @RequestBody AckBody b) { return portal.acknowledge(CurrentUser.require(), po, b.response(), b.promisedDate(), b.note()); }

    @PostMapping("/orders/{po}/shipments")
    @RequirePermission(SrcPermissions.PORTAL_ORDERS)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc ship(@PathVariable("po") String po, @RequestBody ShipBody b) { return portal.ship(CurrentUser.require(), po, b.shipDate(), b.expectedArrival(), b.carrier(), b.trackingRef(), b.lines()); }

    @PostMapping("/orders/{po}/invoices")
    @RequirePermission(SrcPermissions.PORTAL_INVOICE)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc invoice(@PathVariable("po") String po, @RequestBody InvoiceBody b) { return portal.invoice(CurrentUser.require(), po, b.invoiceNumber(), b.invoiceDate(), b.amount(), b.note()); }

    @GetMapping("/scorecard")
    @RequirePermission(SrcPermissions.PORTAL_SCORECARD)
    public Map<String, Object> scorecard() { return portal.scorecard(CurrentUser.require()); }

    @GetMapping("/queries")
    @RequirePermission(SrcPermissions.PORTAL_QUERY)
    public List<Doc> queries() { return portal.queries(CurrentUser.require()); }

    @PostMapping("/queries")
    @RequirePermission(SrcPermissions.PORTAL_QUERY)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc raise(@RequestBody QueryBody b) { return portal.raiseQuery(CurrentUser.require(), b.subject(), b.category(), b.relatedDoc(), b.text()); }

    @PostMapping("/queries/{number}/reply")
    @RequirePermission(SrcPermissions.PORTAL_QUERY)
    public Doc reply(@PathVariable("number") String number, @RequestBody ReplyBody b) { return portal.replyQuery(CurrentUser.require(), number, b.text()); }

    @GetMapping("/registration")
    @RequirePermission(SrcPermissions.PORTAL_REGISTER)
    public Map<String, Object> registration() { return portal.registration(CurrentUser.require()); }

    @PostMapping("/registration/documents")
    @RequirePermission(SrcPermissions.PORTAL_REGISTER)
    @ResponseStatus(HttpStatus.CREATED)
    public Doc document(@RequestBody DocBody b) { return portal.addDocument(CurrentUser.require(), b.docType(), b.reference(), b.issuedOn(), b.validTo()); }
}
