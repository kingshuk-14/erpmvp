package com.alphaxine.alphavyne.fi.internal.config;

import com.alphaxine.alphavyne.fi.api.FiRevenue;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Configuration keys of wave A2 revenue recognition (A-1301). Every switch defaults to OFF and every value to empty: the method is pending the chartered accountant's signature. */
@Component
public class FiRevenueConfigKeys implements ConfigKeyProvider {
    @Override
    public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(FiRevenue.CFG_ENABLED, ValueType.BOOLEAN, "Revenue recognition (Ind AS 115, A-1301), per company code or for all: when on, a results analysis run may post contract assets, contract liabilities and deferred revenue (reversed each period) for the revenue contracts of Project System. Cannot be turned on until the method is signed (fi.revenue.method_signed true, with the signer and the date); the console refuses it and the posting code refuses to run without it. Off by default: no recognition posting exists and the ledger is identical to the ledger without the feature.", false),
                new ConfigKeySpec(FiRevenue.CFG_METHOD_SIGNED, ValueType.BOOLEAN, "Revenue recognition (A-1301): the chartered accountant has signed the recognition method (which method applies to which kind of contract, the estimate of total cost, the treatment of billing in excess and of loss-making contracts). Set it only on the signed document: it needs the signer's name and the date of signing (the two keys below) and cannot be switched off while recognition is on. Pending approval: false.", false),
                new ConfigKeySpec(FiRevenue.CFG_SIGNER, ValueType.STRING, "Revenue recognition (A-1301): name of the chartered accountant who signed the method (with membership number if you wish). Required before fi.revenue.method_signed can be set.", "unsigned"),
                new ConfigKeySpec(FiRevenue.CFG_SIGNED_ON, ValueType.STRING, "Revenue recognition (A-1301): date of the signature, YYYY-MM-DD. Required before fi.revenue.method_signed can be set.", "unsigned"),
                new ConfigKeySpec(FiRevenue.CFG_WIP_ENABLED, ValueType.BOOLEAN, "Revenue recognition (A-1301): also hold the cost incurred on a point-in-time contract as contract WIP until its revenue is recognised (Dr WIP, Cr cost deferral, reversed each period). Needs fi.revenue.recognition.enabled. Pending the accountant's decision on capitalising contract-fulfilment cost (approval A-1334): off.", false),
                new ConfigKeySpec(FiRevenue.CFG_WIP_LABOUR, ValueType.BOOLEAN, "Revenue recognition: include LABOUR cost bookings (Controlling only, A-760) in the contract WIP. Off by default: labour is a standard cost, not a payroll cost.", false),
                new ConfigKeySpec(FiRevenue.CFG_EXCLUDED_COSTS, ValueType.STRING_LIST, "Revenue recognition, cost-to-cost method: the project cost elements that do not measure progress (wasted material, rework, costs not related to performance, Ind AS 115 B19). Empty (default) = every project cost counts.", java.util.List.of()),
                new ConfigKeySpec(FiRevenue.CFG_HOURS_BASIS, ValueType.STRING, "Revenue recognition, input method on hours: APPROVED = every approved hour charged to the project, BILLABLE = only hours flagged billable. Default APPROVED.", "APPROVED"));
    }
}
