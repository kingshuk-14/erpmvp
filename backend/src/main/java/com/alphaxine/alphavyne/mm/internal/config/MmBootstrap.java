package com.alphaxine.alphavyne.mm.internal.config;

import com.alphaxine.alphavyne.mm.internal.service.StockService;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(6)
public class MmBootstrap implements ApplicationRunner {
    private final NumberingApi numbering;

    public MmBootstrap(NumberingApi numbering) { this.numbering = numbering; }

    @Override
    public void run(ApplicationArguments args) {
        numbering.ensureRange(StockService.MATDOC_RANGE, "*", 0, "MD-", 9, "Material documents (every stock movement)");
    }
}
