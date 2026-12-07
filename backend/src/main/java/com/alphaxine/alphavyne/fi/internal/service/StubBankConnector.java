package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.BankConnector;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The only bank adapter that ships: not connected to any bank, reports nothing (approval A-28). */
@Component
public class StubBankConnector implements BankConnector {
    @Override public String name() { return "STUB (not connected)"; }
    @Override public boolean live() { return false; }
    @Override public Optional<BankBalance> balance(String companyCode, String account, LocalDate asOf) { return Optional.empty(); }
}
