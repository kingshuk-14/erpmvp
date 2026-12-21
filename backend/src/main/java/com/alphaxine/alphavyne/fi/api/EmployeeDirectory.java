package com.alphaxine.alphavyne.fi.api;

import java.util.Optional;

/** Lets Finance check the employee of an expense claim without reading HCM data: published by the HR module. No bank or pay data crosses this interface (approval A-344). */
public interface EmployeeDirectory {
    /** @param userName login name of the employee, if HR records one (a claim cannot be approved by its own claimant) */
    record Employee(String number, String name, boolean active, String companyCode, String userName) {}

    Optional<Employee> find(String employeeNumber);
}
