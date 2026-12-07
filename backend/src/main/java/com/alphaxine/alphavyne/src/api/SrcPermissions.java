package com.alphaxine.alphavyne.src.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class SrcPermissions implements PermissionProvider {
    /** Launcher tile and coarse gate of the sourcing document endpoints (the DocEngine then enforces each document type and action). */
    public static final String MODULE_ACCESS = "src.module.access";
    public static final String COMPARISON_READ = "src.comparison.read";
    public static final String ANALYTICS_READ = "src.analytics.read", SUPPLIER360_READ = "src.supplier360.read", RISK_RUN = "src.risk.run", SCORECARD_RUN = "src.scorecard.run",
            CONTRACT_SWEEP = "src.contract.sweep", COMPLIANCE_SCAN = "src.compliance.scan", AUCTION_READ_LIVE = "src.auction.live", RESPONSE_SCORES = "src.rfxresp.scores", ONBOARDING_READ = "src.onboarding.read",
            SHORTLIST_READ = "src.shortlist.read";
    /** The supplier portal: a separate launcher tile and a role of its own that holds nothing but these. */
    public static final String PORTAL_ACCESS = "src.portal.access", PORTAL_RFX = "src.portal.rfx", PORTAL_AUCTION = "src.portal.auction", PORTAL_ORDERS = "src.portal.orders", PORTAL_INVOICE = "src.portal.invoice",
            PORTAL_SCORECARD = "src.portal.scorecard", PORTAL_QUERY = "src.portal.query", PORTAL_REGISTER = "src.portal.register";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new SrcDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Sourcing module"),
                new PermissionDef(COMPARISON_READ, "View the comparative statement (bid scoring) of an RFQ and export it"),
                new PermissionDef(ANALYTICS_READ, "View spend analytics, category savings, contract compliance and ESG / diversity reports"),
                new PermissionDef(SUPPLIER360_READ, "View the supplier 360 profile"), new PermissionDef(RISK_RUN, "Run the supplier risk refresh"),
                new PermissionDef(SCORECARD_RUN, "Run supplier scorecards"), new PermissionDef(CONTRACT_SWEEP, "Run the contract expiry, renewal and obligation sweep"),
                new PermissionDef(COMPLIANCE_SCAN, "Run the maverick-spend scan"), new PermissionDef(AUCTION_READ_LIVE, "Watch an auction live (all bids and ranking)"),
                new PermissionDef(RESPONSE_SCORES, "Enter manual scores for questionnaire answers"), new PermissionDef(ONBOARDING_READ, "View the onboarding checklist of a supplier registration"),
                new PermissionDef(SHORTLIST_READ, "Shortlist suppliers and benchmark prices"),
                new PermissionDef(PORTAL_ACCESS, "Open the supplier portal (external suppliers only)"), new PermissionDef(PORTAL_RFX, "Portal: see invited sourcing events and respond with answers and prices"),
                new PermissionDef(PORTAL_AUCTION, "Portal: take part in invited auctions"), new PermissionDef(PORTAL_ORDERS, "Portal: see own purchase orders, acknowledge them and send shipping notices"),
                new PermissionDef(PORTAL_INVOICE, "Portal: submit invoices against own purchase orders"), new PermissionDef(PORTAL_SCORECARD, "Portal: see own scorecard"),
                new PermissionDef(PORTAL_QUERY, "Portal: raise and answer queries and disputes"), new PermissionDef(PORTAL_REGISTER, "Portal: complete a registration and upload document references (applicants)"));
    }
}
