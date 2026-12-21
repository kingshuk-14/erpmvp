package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Align;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.Col;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW4;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Delivery paperwork (SD-052): the packing list (handling units and what is in them, without prices) and the shipping labels (one page per handling unit) of a delivery. The delivery note without prices is
 * the existing output of {@link SdOutputService}. Reading only; closed until sd.w4.shipping_paperwork is on. Nothing here is a statutory document.
 */
@Service
public class SdW4Output {
    private final RecordStores stores;
    private final ConfigApi config;
    private final MasterDataDirectory md;
    private final SdW3Service w3;

    public SdW4Output(RecordStores stores, ConfigApi config, MasterDataDirectory md, SdW3Service w3) { this.stores = stores; this.config = config; this.md = md; this.w3 = w3; }

    private Doc delivery(String number) {
        Doc dl = stores.of("sd").find(SdDocTypes.DELIVERY, number).orElseThrow(() -> new PlatformException.NotFound("Delivery " + number + " does not exist."));
        if (!config.bool(SdW4.CFG_PAPERWORK, dl.companyCode())) throw new PlatformException.Conflict("Delivery paperwork is switched off (configuration " + SdW4.CFG_PAPERWORK + ").");
        if (List.of("CANCELLED", "REVERSED").contains(dl.status())) throw new PlatformException.Invalid("Delivery " + number + " is " + dl.status() + "; there is nothing to ship.");
        return dl;
    }

    /** One entry per handling unit: id, packaging, gross weight and its contents. A delivery without packing documents is one unit holding every line. */
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> units(Doc dl) {
        Map<String, Map<String, Object>> byUnit = new LinkedHashMap<>();
        for (Object o : (List<Object>) w3.packingList(dl.number()).get("rows")) {
            Map<String, Object> r = (Map<String, Object>) o;
            Map<String, Object> u = byUnit.computeIfAbsent(String.valueOf(r.get("huId")), k -> Data.mapOf("huId", k, "packaging", r.get("packaging"), "grossG", r.get("grossWeightG"), "items", new ArrayList<Object>()));
            ((List<Object>) u.get("items")).add(r);
        }
        if (byUnit.isEmpty()) {
            List<Object> items = new ArrayList<>();
            for (Map<String, Object> l : Data.lines(dl.data())) items.add(Data.mapOf("line", Data.lng(l, "lineNo"), "material", Data.str(l, "material"), "qtyMilli", Qty.milli(l, "qty")));
            byUnit.put("1", Data.mapOf("huId", "1", "packaging", null, "grossG", null, "items", items));
        }
        return new ArrayList<>(byUnit.values());
    }

    private String desc(Object material) { String m = material == null ? null : String.valueOf(material); return m == null ? "" : md.materialDescription(m).map(x -> m + " " + x).orElse(m); }

    private String address(String partner) {
        if (partner == null) return "";
        return md.partnerCard(partner).map(c -> {
            StringBuilder b = new StringBuilder(c.name() == null ? partner : c.name());
            if (c.address() != null) b.append('\n').append(c.address());
            if (c.city() != null) b.append('\n').append(c.city());
            if (c.country() != null) b.append(' ').append(c.country());
            return b.toString();
        }).orElse(partner);
    }

    private String shipTo(Doc dl) {
        Doc so = stores.of("sd").find(SdDocTypes.ORDER, String.valueOf(Data.str(dl.data(), "salesOrder"))).orElse(null);
        String p = so != null && Data.str(so.data(), "shipTo") != null ? Data.str(so.data(), "shipTo") : so != null ? Data.str(so.data(), "customer") : dl.partnerId();
        return address(p);
    }

    public byte[] packingListPdf(String number) {
        Doc dl = delivery(number);
        String co = dl.companyCode();
        PdfBuilder p = new PdfBuilder(config.string(SdA1Config.OUTPUT_FOOTER, co));
        double x = PdfBuilder.MARGIN, w = p.usable();
        String name = config.string(SdA1Config.OUTPUT_NAME, co);
        if (!name.isBlank()) p.text(name, x, w, 15, true, Align.LEFT).advance(21);
        p.rule().advance(8).text("Packing list", x, w, 13, true, Align.CENTER).advance(22);
        StringBuilder meta = new StringBuilder("Delivery: ").append(dl.number()).append("\nSales order: ").append(Data.str(dl.data(), "salesOrder")).append("\nDate: ").append(dl.docDate());
        if (Data.str(dl.data(), "carrier") != null) meta.append("\nCarrier: ").append(Data.str(dl.data(), "carrier"));
        if (Data.str(dl.data(), "trackingRef") != null) meta.append("\nTracking: ").append(Data.str(dl.data(), "trackingRef"));
        double hl = p.block("Ship to\n" + shipTo(dl), x, w / 2 - 10, 9, false), hr = p.block(meta.toString(), x + w / 2, w / 2, 9, false);
        p.advance(Math.max(hl, hr) + 10);
        List<Col> cols = List.of(new Col("Unit", 60, Align.LEFT), new Col("Packaging", 80, Align.LEFT), new Col("Description", 245, Align.LEFT), new Col("Line", 40, Align.RIGHT), new Col("Qty", 90, Align.RIGHT));
        List<List<String>> rows = new ArrayList<>();
        long gross = 0;
        List<Map<String, Object>> units = units(dl);
        for (Map<String, Object> u : units) {
            boolean first = true;
            gross += u.get("grossG") == null ? 0 : Data.lng(u, "grossG");
            @SuppressWarnings("unchecked") List<Object> items = (List<Object>) u.get("items");
            for (Object o : items) {
                @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o;
                rows.add(List.of(first ? String.valueOf(u.get("huId")) : "", first && u.get("packaging") != null ? String.valueOf(u.get("packaging")) : "", desc(r.get("material")), String.valueOf(r.get("line")), Qty.text(Data.lng(r, "qtyMilli"))));
                first = false;
            }
        }
        p.table(cols, rows, 8.5);
        p.advance(8).ensure(30);
        p.paragraph(units.size() + " handling unit(s)" + (gross > 0 ? ", total gross weight " + gross + " g" : ""), x, w, 9, true);
        return p.build();
    }

    /** One page per handling unit: the ship-to address, the delivery and order numbers and "unit i of n". */
    public byte[] labelsPdf(String number) {
        Doc dl = delivery(number);
        String co = dl.companyCode();
        PdfBuilder p = new PdfBuilder(config.string(SdA1Config.OUTPUT_FOOTER, co));
        double x = PdfBuilder.MARGIN, w = p.usable();
        List<Map<String, Object>> units = units(dl);
        Doc so = stores.of("sd").find(SdDocTypes.ORDER, String.valueOf(Data.str(dl.data(), "salesOrder"))).orElse(null);
        int i = 0;
        for (Map<String, Object> u : units) {
            if (i++ > 0) p.newPage();
            String from = config.string(SdA1Config.OUTPUT_NAME, co);
            if (!from.isBlank()) p.text("From: " + from, x, w, 9, false, Align.LEFT).advance(18);
            p.rule().advance(10).text("SHIP TO", x, w, 10, true, Align.LEFT).advance(16);
            p.paragraph(shipTo(dl), x, w, 16, true);
            p.advance(14).rule().advance(10);
            p.text("Delivery " + dl.number(), x, w, 14, true, Align.LEFT).advance(20);
            p.text("Order " + Data.str(dl.data(), "salesOrder") + (so != null && Data.str(so.data(), "customerPO") != null ? "   Your order " + Data.str(so.data(), "customerPO") : ""), x, w, 11, false, Align.LEFT).advance(18);
            if (so != null && Data.str(so.data(), "shippingCondition") != null) { p.text("Shipping: " + Data.str(so.data(), "shippingCondition"), x, w, 11, false, Align.LEFT).advance(18); }
            p.text("Unit " + u.get("huId") + "   (" + i + " of " + units.size() + ")", x, w, 20, true, Align.LEFT).advance(30);
            if (u.get("grossG") != null) p.text("Gross weight " + u.get("grossG") + " g", x, w, 11, false, Align.LEFT).advance(18);
            @SuppressWarnings("unchecked") List<Object> items = (List<Object>) u.get("items");
            for (Object o : items) {
                @SuppressWarnings("unchecked") Map<String, Object> r = (Map<String, Object>) o;
                p.text(Qty.text(Data.lng(r, "qtyMilli")) + " x " + desc(r.get("material")), x, w, 10, false, Align.LEFT).advance(15);
            }
        }
        return p.build();
    }
}
