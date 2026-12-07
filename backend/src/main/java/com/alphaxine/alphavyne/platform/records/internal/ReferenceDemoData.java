package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** DEMO data only: the example configuration records modules offer (asset classes, valuation classes, storage types...), loaded into empty kinds. */
@Component
@Order(25)
public class ReferenceDemoData implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(ReferenceDemoData.class);
    private final List<DocTypeProvider> providers;
    private final ReferenceService refs;
    private final boolean demo;

    public ReferenceDemoData(List<DocTypeProvider> providers, ReferenceService refs, @Value("${alphavyne.demo-data:false}") boolean demo) {
        this.providers = providers;
        this.refs = refs;
        this.demo = demo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!demo) return;
        int n = 0;
        for (DocTypeProvider p : providers) {
            for (RefKind k : p.refKinds()) {
                Principal sys = new Principal("system.demo", "system.demo", "Demo seed", Set.of(k.readPermission(), k.updatePermission()), Map.of());
                if (!refs.list(k.module(), k.kind(), sys).isEmpty()) continue;
                for (DocTypeProvider.RefSeed s : p.demoReferenceData()) {
                    if (!s.kind().equals(k.kind())) continue;
                    refs.create(k.module(), k.kind(), new ReferenceService.Change(s.code(), true, s.fields()), sys);
                    n++;
                }
            }
        }
        if (n > 0) log.info("Loaded {} demo configuration records", n);
    }
}
