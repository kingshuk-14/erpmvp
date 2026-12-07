package com.alphaxine.alphavyne.platform.iam.internal;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * First start: publishes permissions, then (local mode, empty user table) creates the bootstrap administrator.
 * The password comes from BOOTSTRAP_ADMIN_PASSWORD; if unset a random one is generated and logged ONCE.
 * Demo users are created only when alphavyne.demo-data=true and are labelled as demo.
 */
@Component
@Order(10)
public class BootstrapLoader implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(BootstrapLoader.class);
    private static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final PermissionSync sync;
    private final SodService sod;
    private final IamService iam;
    private final IamStore store;
    private final AuthSettings settings;
    private final String adminPassword;
    private final boolean demo;

    public BootstrapLoader(PermissionSync sync, SodService sod, IamService iam, IamStore store, AuthSettings settings,
                           @Value("${alphavyne.auth.bootstrap-admin-password:}") String adminPassword,
                           @Value("${alphavyne.demo-data:false}") boolean demo) {
        this.sync = sync;
        this.sod = sod;
        this.iam = iam;
        this.store = store;
        this.settings = settings;
        this.adminPassword = adminPassword;
        this.demo = demo;
    }

    @Override
    public void run(ApplicationArguments args) {
        sync.sync();
        if (demo) sod.seedDefaultsIfEmpty();   // starter segregation-of-duties rules (demo configuration)
        if (settings.oidc() || store.countUsers() > 0) return;
        String pw = adminPassword == null || adminPassword.isBlank() ? randomPassword() : adminPassword;
        iam.createUser(new IamService.NewUser("admin", "Administrator", null, pw, List.of(IamService.ADMIN_ROLE),
                Map.of("COMPANY_CODE", List.of("*"), "PLANT", List.of("*"))), "system.bootstrap");
        if (adminPassword == null || adminPassword.isBlank()) {
            log.warn("Created user 'admin' with generated password: {}  (shown once; set BOOTSTRAP_ADMIN_PASSWORD to choose one)", pw);
        } else {
            log.info("Created user 'admin' with the password from BOOTSTRAP_ADMIN_PASSWORD");
        }
        if (demo) {
            String demoPw = "demo-password-123";
            iam.createUser(new IamService.NewUser("fin.user", "Finance User (demo)", null, demoPw, List.of("FINANCE_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("viewer", "Finance Viewer (demo)", null, demoPw, List.of("FINANCE_VIEWER"),
                    Map.of("COMPANY_CODE", List.of("1000"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("buyer", "Buyer (demo)", null, demoPw, List.of("PROCUREMENT_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("approver", "Approver (demo)", null, demoPw, List.of("APPROVER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("warehouse", "Warehouse clerk (demo)", null, demoPw, List.of("WAREHOUSE_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("sales", "Sales clerk (demo)", null, demoPw, List.of("SALES_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("production", "Production planner (demo)", null, demoPw, List.of("PRODUCTION_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("quality", "Quality inspector (demo)", null, demoPw, List.of("QUALITY_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("controller", "Controller (demo)", null, demoPw, List.of("CONTROLLER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("maintenance", "Maintenance planner (demo)", null, demoPw, List.of("MAINTENANCE_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("projects", "Project manager (demo)", null, demoPw, List.of("PROJECT_MANAGER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("hr", "HR administrator (demo)", null, demoPw, List.of("HR_USER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("employee", "Employee (demo)", null, demoPw, List.of("EMPLOYEE"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            iam.createUser(new IamService.NewUser("manager", "Manager (demo)", null, demoPw, List.of("MANAGER"),
                    Map.of("COMPANY_CODE", List.of("1000"), "PLANT", List.of("1010"))), "system.bootstrap");
            log.warn("DEMO users fin.user, viewer, buyer, approver, warehouse, sales, production, quality, controller, maintenance, projects, hr, employee and manager created with a well-known password. Never enable demo data in production.");
        }
    }

    private static String randomPassword() {
        SecureRandom r = new SecureRandom();
        while (true) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 20; i++) sb.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
            if (!sb.toString().toLowerCase().contains("admin")) return sb.toString();   // password policy forbids the username
        }
    }
}
