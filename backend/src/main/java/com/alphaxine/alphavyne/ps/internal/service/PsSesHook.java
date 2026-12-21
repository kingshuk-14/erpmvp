package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW2;
import com.alphaxine.alphavyne.ps.api.ServiceEntryBooker;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Service entry sheet of an external supplier's work on a project (PS-051): the sheet is checked against the project, submitted, approved by a person other than its creator, and only then booked as a
 * service receipt through {@link ServiceEntryBooker}. With no booker the booking is refused (fail closed). Refused while ps.ses.enabled is off.
 */
@Component
public class PsSesHook implements DocHook {
    private final RecordStores stores;
    private final ConfigApi config;
    private final List<ServiceEntryBooker> bookers;

    @Autowired
    public PsSesHook(RecordStores stores, ConfigApi config, List<ServiceEntryBooker> bookers) { this.stores = stores; this.config = config; this.bookers = bookers; }

    @Override public String module() { return "ps"; }
    @Override public String kind() { return PsW2.SES; }

    private void require(Doc d) { if (!config.bool(PsW2.CFG_SES_ENABLED, d.companyCode())) throw new PlatformException.Conflict("Service entry sheets are switched off (ps.ses.enabled)."); }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        require(d);
        List<String> e = new ArrayList<>();
        Doc prj = stores.of("ps").find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElse(null);
        if (prj == null) e.add("Project " + Data.str(d.data(), "project") + " does not exist.");
        else {
            if (!prj.companyCode().equals(d.companyCode())) e.add("The project belongs to company code " + prj.companyCode() + ".");
            if (Data.str(d.data(), "wbs") != null && !PsW2Validators.wbsOf(prj).contains(Data.str(d.data(), "wbs"))) e.add("WBS element " + Data.str(d.data(), "wbs") + " is not in the project.");
        }
        long total = 0;
        int n = 0;
        for (Map<String, Object> l : Data.lines(d.data())) { n++; if (Data.lng(l, "qtyMilli") <= 0 || Data.lng(l, "unitPrice") <= 0) e.add("Line " + n + ": quantity and price must be greater than zero."); total += java.math.BigDecimal.valueOf(Data.lng(l, "qtyMilli")).multiply(java.math.BigDecimal.valueOf(Data.lng(l, "unitPrice"))).divide(java.math.BigDecimal.valueOf(1000), 0, java.math.RoundingMode.HALF_UP).longValue(); }
        if (n == 0) e.add("At least one line is required.");
        if (!e.isEmpty()) throw new PlatformException.Invalid(e);
        return d.withAmount(total);
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        require(d);
        return switch (action) {
            case "approve" -> {
                if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who created the sheet cannot approve it.");
                yield d.put("approvedBy", by.username());
            }
            case "book" -> {
                List<ServiceEntryBooker> real = bookers.stream().filter(b -> !(b instanceof FailClosedBooker)).toList();
                if (real.isEmpty()) throw new PlatformException.Conflict("Materials Management provides no service receipt booking here; the sheet stays approved.");
                List<ServiceEntryBooker.Line> lines = new ArrayList<>();
                for (Map<String, Object> l : Data.lines(d.data())) lines.add(new ServiceEntryBooker.Line(Data.str(l, "description"), Data.lng(l, "qtyMilli"), Data.lng(l, "unitPrice")));
                yield d.put("receipt", real.get(0).book(d.companyCode(), Data.str(d.data(), "purchaseOrder"), Data.lng(d.data(), "poLine"), d.number(), lines, by.username()));
            }
            default -> d;
        };
    }

    /** The booker that ships: it books nothing. Materials Management replaces it by providing its own. */
    @Component
    public static class FailClosedBooker implements ServiceEntryBooker {
        @Override public String book(String companyCode, String purchaseOrder, long poLine, String sheet, List<Line> lines, String by) { throw new PlatformException.Conflict("Materials Management provides no service receipt booking here; the sheet stays approved."); }
    }
}
