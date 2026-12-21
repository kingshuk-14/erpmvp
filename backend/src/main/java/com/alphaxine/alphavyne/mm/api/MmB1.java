package com.alphaxine.alphavyne.mm.api;

/** Wave B1 Purchasing: names of switches. Every switch defaults to OFF. */
public final class MmB1 {
    private MmB1() {}

    /** MM-034 (the A1 open item): a price entered by a purchase-order change document is checked against the purchasing price condition like a new order's price. */
    public static final String CFG_CHANGE_PRICE_CHECK = "mm.po.change_price_check";
}
