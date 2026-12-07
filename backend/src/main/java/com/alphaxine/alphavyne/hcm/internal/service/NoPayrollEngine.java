package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.PayrollEngine;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.List;
import org.springframework.stereotype.Component;

/** Placeholder: AlphaVyne ships no payroll calculation. A signed-off engine (approval A-20) replaces it by providing its own PayrollEngine bean. */
@Component
public class NoPayrollEngine implements PayrollEngine {
    @Override public boolean available() { return false; }

    @Override public List<ResultLine> calculate(Request request) { throw new PlatformException.Conflict("No payroll engine is installed."); }
}
