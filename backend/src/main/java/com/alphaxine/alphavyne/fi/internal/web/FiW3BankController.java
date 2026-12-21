package com.alphaxine.alphavyne.fi.internal.web;

import com.alphaxine.alphavyne.fi.api.FiW3Bank;
import com.alphaxine.alphavyne.fi.internal.service.FiPayFileService;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap wave 3 Finance, bank payment files (FI-063): generate, list, and record the bank's status report. */
@RestController
@RequestMapping("/api/finance/w3/bank")
public class FiW3BankController {
    private final FiPayFileService svc;
    private final com.alphaxine.alphavyne.fi.internal.service.FiVirtualAccountService va;
    private final com.alphaxine.alphavyne.platform.records.api.DocEngine engine;

    public FiW3BankController(FiPayFileService svc, com.alphaxine.alphavyne.fi.internal.service.FiVirtualAccountService va, com.alphaxine.alphavyne.platform.records.api.DocEngine engine) { this.svc = svc; this.va = va; this.engine = engine; }

    @PostMapping("/payfiles/generate")
    @RequirePermission(FiW3Bank.P_PAYFILE_GENERATE)
    public Doc generate(@RequestBody Map<String, Object> body) {
        String payrun = Data.str(body, "payrun");
        CompanyScope.require(svc.companyOfRun(payrun));
        return svc.generate(payrun, Data.str(body, "format"), CurrentUser.require());
    }

    @GetMapping("/payfiles/list")
    @RequirePermission(FiW3Bank.P_PAYFILE_READ)
    public List<Doc> list(@RequestParam("company") String company) { CompanyScope.require(company); return svc.list(company); }

    @PostMapping("/payfiles/status")
    @RequirePermission(FiW3Bank.P_PAYFILE_STATUS)
    public Doc status(@RequestBody Map<String, Object> body) { CompanyScope.require(svc.companyOfFile(Data.str(body, "file"))); return svc.importStatus(Data.str(body, "file"), Data.str(body, "csv"), CurrentUser.require()); }

    @GetMapping("/virtual/propose")
    @RequirePermission(FiW3Bank.P_VIRTUAL)
    public Map<String, Object> propose(@RequestParam("statement") String statement) { CompanyScope.require(va.companyOfStatement(statement)); return va.propose(statement); }

    @PostMapping("/virtual/receipts")
    @RequirePermission(FiW3Bank.P_VIRTUAL)
    public Map<String, Object> receipts(@RequestBody Map<String, Object> body) {
        String statement = Data.str(body, "statement");
        CompanyScope.require(va.companyOfStatement(statement));
        return va.createReceipts(statement, engine, CurrentUser.require());
    }
}
