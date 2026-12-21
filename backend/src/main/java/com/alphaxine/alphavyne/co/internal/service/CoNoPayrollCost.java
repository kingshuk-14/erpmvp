package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.PayrollCostSource;
import org.springframework.stereotype.Component;

/** The payroll cost source that ships with Controlling: it finds no run. The service asks every registered source and uses the first that finds the run, so the wiring adapter simply adds one. */
@Component
public class CoNoPayrollCost extends PayrollCostSource.None {}
