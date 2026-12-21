package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.ContractRenewalApi;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ContractRenewals implements ContractRenewalApi {
    private final RecordStores stores;

    public ContractRenewals(RecordStores stores) { this.stores = stores; }

    @Override
    public List<Expiring> endingBetween(String from, String upTo, Principal by) {
        List<Expiring> out = new ArrayList<>();
        RecordStore s = stores.of("sd");
        for (Doc d : s.list(RecordStore.Query.of(SdExt.CONTRACT).status("ACTIVE").limit(2000))) {
            String end = Data.str(d.data(), "validTo");
            if (end != null && end.compareTo(from) >= 0 && end.compareTo(upTo) <= 0 && by.canAccess(Principal.SCOPE_COMPANY_CODE, d.companyCode() == null ? "" : d.companyCode()))
                out.add(new Expiring("CONTRACT", d.number(), d.partnerId(), Data.str(d.data(), "currency"), end, Data.lng(d.data(), "targetValue"), d.status()));
        }
        for (Doc d : s.list(RecordStore.Query.of(SdExt.SUBSCRIPTION).status("ACTIVE").limit(2000))) {
            String end = Data.str(d.data(), "endDate");
            if (end != null && end.compareTo(from) >= 0 && end.compareTo(upTo) <= 0 && by.canAccess(Principal.SCOPE_COMPANY_CODE, d.companyCode() == null ? "" : d.companyCode()))
                out.add(new Expiring("SUBSCRIPTION", d.number(), d.partnerId(), Data.str(d.data(), "currency"), end, Data.lng(d.data(), "periodAmount"), d.status()));
        }
        return out;
    }
}
