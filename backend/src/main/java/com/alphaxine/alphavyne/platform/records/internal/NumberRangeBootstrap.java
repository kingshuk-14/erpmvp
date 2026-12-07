package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** At start-up gives every declared document type a number range if it has none (never touches existing ranges). */
@Component
@Order(5)
public class NumberRangeBootstrap implements ApplicationRunner {
    private final List<DocTypeProvider> providers;
    private final NumberingApi numbering;

    public NumberRangeBootstrap(List<DocTypeProvider> providers, NumberingApi numbering) {
        this.providers = providers;
        this.numbering = numbering;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (DocTypeProvider p : providers) {
            for (DocType t : p.docTypes()) {
                numbering.ensureRange(t.numberKey(), "*", 0, t.prefix() + "-", 7, "Document numbers: " + t.label() + " (" + t.module() + ")");
            }
        }
    }
}
