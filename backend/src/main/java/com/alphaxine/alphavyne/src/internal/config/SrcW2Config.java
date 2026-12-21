package com.alphaxine.alphavyne.src.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.src.api.SrcW2;
import java.util.List;
import org.springframework.stereotype.Component;

/** Wave W2 switches of Sourcing. All off (or 0 = none) by default. */
@Component
public class SrcW2Config implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(SrcW2.CFG_GUIDED, ValueType.BOOLEAN, "Guided requests (SRC-059): a requester picks a service from the services catalogue and the system checks the catalogue's limits and creates a draft purchase requisition. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_SECURITY, ValueType.BOOLEAN, "Bid security records (SRC-052): earnest money, performance guarantees and tender fees are recorded against an event or contract, then released or forfeited. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_PORTAL_RATE, ValueType.NUMBER, "Supplier portal rate limit (SRC-050): the most requests one portal login may make per minute (0 = no limit). Uses the shared limiter of the platform when it is on.", 0),
                new ConfigKeySpec(SrcW2.CFG_PUBLIC_EVENTS, ValueType.BOOLEAN, "Open sourcing events (SRC-005): an event marked publicEvent is visible to, and open for bids from, every registered portal supplier, not only invitees. Exposure decision A-26/A-1969. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_INVITE_EMAIL, ValueType.BOOLEAN, "Invitation of a supplier to an event by e-mail (SRC-005). Needs src.portal.base_url. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_PORTAL_URL, ValueType.STRING, "Address of the supplier portal that an e-mail invitation points to (no default).", ""),
                new ConfigKeySpec(SrcW2.CFG_FILES, ValueType.BOOLEAN, "Files on sourcing documents (SRC-006, SRC-019, SRC-031): bids, supplier documents and events. Needs the platform attachment API; without it uploads are refused. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_FILES_MAX, ValueType.NUMBER, "Largest file accepted, in bytes (0 = uploads refused).", 0),
                new ConfigKeySpec(SrcW2.CFG_FILES_TYPES, ValueType.STRING, "Content types accepted, comma separated (blank = uploads refused).", ""),
                new ConfigKeySpec(SrcW2.CFG_INV_LINES, ValueType.BOOLEAN, "Supplier invoices with lines and credit memos through the portal (SRC-046): lines are checked against the order, the total is computed from them. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_INV_PRICE_TOL, ValueType.NUMBER, "Supplier invoice lines: the largest accepted difference of the unit price from the order price, in basis points (0 = the price must match exactly).", 0),
                new ConfigKeySpec(SrcW2.CFG_INV_CREATE_IV, ValueType.BOOLEAN, "Accepting a supplier invoice with lines creates the draft vendor invoice in Materials (SRC-046) for verification. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_REG_QUESTIONNAIRE, ValueType.BOOLEAN, "A supplier registration cannot be approved until the mandatory questions of its category's registration questionnaire (the category's default questionnaire, an active template) are answered (SRC-018). Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_ACK_UPDATES_PO, ValueType.BOOLEAN, "An accepted supplier answer that proposes a new delivery date (SRC-044) sets that date on the open lines of the purchase order. Off by default: the proposal is only recorded.", false),
                new ConfigKeySpec(SrcW2.CFG_PORTAL_PAYMENTS, ValueType.BOOLEAN, "Supplier portal shows payment status of the supplier's own invoices (SRC-047). Needs Finance to supply the data; without it the portal says so. Off by default.", false),
                new ConfigKeySpec(SrcW2.CFG_SECURITY_WARN_DAYS, ValueType.NUMBER, "Bid security report: securities that expire within this many days are listed (0 = only those already expired).", 0));
    }
}
