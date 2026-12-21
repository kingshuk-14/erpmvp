package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.fi.api.EmployeeDirectory;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** HR side of the expense claim link (A-1302): Finance asks whether an employee exists and is active. Name, company and login name only; no bank or pay data (approval A-344). */
@Service
public class FiEmployeeDirectory implements EmployeeDirectory {
    private final HcmCore core;

    public FiEmployeeDirectory(HcmCore core) { this.core = core; }

    @Override
    public Optional<Employee> find(String employeeNumber) {
        if (employeeNumber == null) return Optional.empty();
        Optional<Doc> d = core.store().find(com.alphaxine.alphavyne.hcm.api.HcmDocTypes.EMPLOYEE, employeeNumber.trim());
        return d.map(e -> new Employee(e.number(), Data.str(e.data(), "name"), "ACTIVE".equals(e.status()), Data.str(e.data(), "companyCode"), Data.str(e.data(), "userName")));
    }
}
