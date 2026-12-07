package com.alphaxine.alphavyne.mm.api;

/**
 * Implemented by the module that owns a kind of cost object (project, production order, maintenance order) so that a reservation can be validated
 * against the real object without Materials importing that module. A refusal throws a 422 PlatformException with the reason.
 */
public interface CostObjectCheck {
    /** The cost object type this check serves, as in the reservation's costObjectType (PROJECT, PRODUCTION_ORDER, MAINTENANCE_ORDER). */
    String type();

    /** Throws {@code PlatformException.Invalid} when the object does not exist, is closed, or belongs to another company. */
    void validate(String id, String companyCode);
}
