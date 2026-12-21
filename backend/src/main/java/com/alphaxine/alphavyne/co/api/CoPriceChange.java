package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * CO-073 standard price change on existing stock: the released cost estimates whose standard differs from the price the stock is valued at, with the quantity in stock and the revaluation each would need (read side, always
 * available), and a document that asks Materials and Finance to post it through {@link InventoryRevaluation}. FAILS CLOSED while no adapter exists (A-2179). Off by default.
 */
public final class CoPriceChange {
    private CoPriceChange() {}

    public static final String DOC = "CO_PRICE_CHANGE";
    public static final String CFG_ENABLED = "co.price_change.enabled", P_READ = "co.pricechange.read";

    public static List<PermissionDef> permissions() { return List.of(new PermissionDef(P_READ, "View the standard price changes that existing stock would need and their value")); }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("co", DOC, "Standard price change").prefix("SPC").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").optionalLines().date("postingDate").currency("currency").company("companyCode")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("plant", "Plant", Type.PLANT, true)).field(new Field("postingDate", "Revaluation date (the estimates released up to it apply)", Type.DATE, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(new Field("total", "Revaluation, minor units (set by the system)", Type.MONEY, false))
                .transition(new Transition("post", "Revalue the stock (goes through the approval chain configured for Standard price change, if any)", List.of("DRAFT"), "POSTED", "co.pricechange.post", true))
                .transition(new Transition("reverse", "Reverse the revaluation", List.of("POSTED"), "REVERSED", "co.pricechange.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }
}
