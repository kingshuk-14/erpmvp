package com.alphaxine.alphavyne.qm.api;

/** What Quality Management asks Production, so that a vision result naming a production order and operation can be checked against the order's routing. Implemented by Production. */
public interface ProductionOperationLookup {
    /** True when the production order exists. */
    boolean orderExists(String productionOrder);

    /** True when the production order has an operation with this number. */
    boolean hasOperation(String productionOrder, String operation);
}
