package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.CostObjectIssues;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

/** Read-only {@link CostObjectIssues} over the material movement documents. */
@Service
public class CostObjectIssuesImpl implements CostObjectIssues {
    private final RecordStores stores;

    public CostObjectIssuesImpl(RecordStores stores) { this.stores = stores; }

    @Override
    public List<Issue> postedIssues(String costObjectType, String costObject) {
        List<Issue> out = new ArrayList<>();
        if (costObjectType == null || costObject == null) return out;
        for (Doc d : stores.of("mm").list(RecordStore.Query.of(MmDocTypes.MOVE).status("POSTED").data("costObject", costObject).limit(50000))) {
            if (!"ISSUE_COST_OBJECT".equals(Data.str(d.data(), "movementType")) || !costObjectType.equals(Data.str(d.data(), "costObjectType"))) continue;
            String date = Data.str(d.data(), "docDate");
            out.add(new Issue(d.number(), d.companyCode(), date == null ? d.docDate() : LocalDate.parse(date), Data.str(d.data(), "wbs")));
        }
        out.sort(Comparator.comparing(Issue::number));
        return out;
    }
}
