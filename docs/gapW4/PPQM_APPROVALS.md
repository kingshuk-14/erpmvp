# Gap wave 4, Production Planning (PP) and Quality Management (QM): decisions that need approval

IDs A-2460..A-2539 are reserved for this part. `docs/APPROVALS_REQUIRED.md` is not edited here; the integrator merges these rows. All rows are OPEN. Every feature below ships behind a setting that is off, and with the setting off the result is identical to before (each has a test that proves it). Nothing here contains statutory content.

| ID | Type | Decision needed | Agent's default meanwhile | Status |
|---|---|---|---|---|
| A-2460 | PRODUCT | Master inspection characteristics and inspection methods (QM rows 1, 2): may inspection plan lines take their limits, unit and method from a shared master record, and who may maintain the masters (permission `qm.mastchar.*`) | `qm.mastchar.enabled` off; no master ships | OPEN |
| A-2461 | PRODUCT | Inspection plan per product family (QM row 40): a family plan applies to every product listed in the family when the product has no plan of its own; activating a plan retires the other plans of the same family | `qm.plan.group_enabled` off | OPEN |
| A-2462 | PRODUCT | Defect recording (QM row 23): defect class and code catalogues, defects recorded against a lot or a result | `qm.defect.enabled` off; no catalogue ships (load by CSV) | OPEN |
| A-2463 | PRODUCT | Critical defects block acceptance (QM row 23): a lot with a recorded critical defect cannot be accepted or accepted with deviation | `qm.defect.block_accept` off | OPEN |
| A-2464 | PRODUCT | Usage decision codes, quality score and follow-up (QM row 24): the score is the pass share less a penalty per defect class; the penalty points are configuration, none ship | `qm.decision.codes_enabled` off | OPEN |
| A-2465 | PRODUCT | Automatic usage decision (QM row 25): a lot whose results are complete and all within limits is accepted by the user "system" (audited); it is a service, a scheduled job and a button, never part of saving results | `qm.decision.auto_enabled` off | OPEN |
| A-2466 | PRODUCT | Batch and serial number on an inspection lot, batch quality status and history (QM row 19) | `qm.lot.batch_enabled` off | OPEN |
| A-2467 | PRODUCT | Notification types (internal, vendor, customer, 8D) and follow-up tasks on a non-conformance report (QM rows 31, 32); an open task blocks closing the report, an 8D needs a cause and a task | `qm.ncr.types_enabled` and `qm.ncr.items_enabled` off | OPEN |
| A-2468 | PRODUCT | Results per sample unit with acceptance and rejection numbers (QM row 20) | `qm.results.units_enabled` off | OPEN |
| A-2469 | PRODUCT | Process capability and characteristic history (QM rows 45, 46): Cp and Cpk are computed from recorded values; the target index is a decision for your quality lead | Read only report; needs `qm.analysis.read` | OPEN |
| A-2470 | PRODUCT | Plant level MRP data per product (PP rows 10, 18, 19, 20, 23): MRP type (ND excludes a product), MRP controller, lot size key (exact, fixed, minimum, maximum, rounding), safety stock, in-house production time and delivery time | `pp.mrp.plant_data_enabled` off; planning uses the old rules | OPEN |
| A-2471 | PRODUCT | Work centre capacity profile (PP rows 40, 5): machines, shifts, minutes per shift, efficiency and queue/move time, with planned downtime reducing the capacity | `pp.capacity.profile_enabled` off | OPEN |
| A-2472 | PRODUCT | Component availability check at release (PP row 45): OFF, WARN (release, shortage kept on the order) or BLOCK (release refused). Materials only, no capacity check | `pp.release.check_mode` = OFF | OPEN |
| A-2473 | PRODUCT | Delivery complete flag and under-delivery tolerance at goods receipt (PP row 48): the tolerance is in basis points of the order quantity; confirming the order (TECO) below the tolerance is refused | `pp.receipt.delivery_complete_enabled` off, tolerance 0 | OPEN |
| A-2474 | PRODUCT | Production versions (PP row 9): a record that ties a product to one BOM and one routing for a lot size range and validity; when several fit, or none fits, the order is refused | `pp.prodversion.enabled` off | OPEN |
| A-2475 | PRODUCT | Cross-module change: `PlmApi` gained two additive default methods (`bomByNumber`, `routingByNumber`) so production can use the BOM and routing a version names | Present, harmless when the flag is off | OPEN |
| A-2476 | PRODUCT | Stock and requirements list and schedule adherence reports (PP rows 26, 79): read only; permissions `pp.stockreq.read` and `pp.report.read` need to be given to roles | Reports exist, no role has them until seeded | OPEN |
| A-2477 | SECURITY | A scheduled MRP run (PP row 33) needs a service principal. The platform has none; a design decision is needed (a named technical user with its own role, or a run as the user who set the schedule) | Not built | OPEN |
| A-2478 | PRODUCT | Net change planning (PP row 15), special procurement keys for subcontracting and stock transfer (PP row 31): need adapters from Materials Management and a decision on planning file semantics | Not built | OPEN |

Rows of the CSVs marked `needs_approval = YES` (PP 49, 54, 56, 60, 62; QM 7, 8, 14, 29, 34, 37, 57, 58, 64) were not started; they are listed in `PPQM_NOTES.md`.
