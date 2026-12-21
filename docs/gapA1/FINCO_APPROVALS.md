# Wave A1 Finance and Controlling: approvals raised (A-1000 to A-1099)

These rows were NOT built. Each needs a decision before work starts. docs/APPROVALS_REQUIRED.md is not edited by this wave; the coordinator merges these.

## A-1000 Cash discount (skonto) in the payment run (FI-055)
- Type: hard-to-reverse accounting (changes the amount paid and posts a discount gain or loss to the ledger).
- Decision needed: how the discount is posted when a vendor invoice is paid inside the discount days.
- Options: (a) gross method: pay the discounted amount and post the difference to a "discount received" account; (b) net method: book the invoice net of discount and post lost discounts as an expense; (c) show the discount on the proposal only and let the payer decide, posting nothing automatically.
- Default if no answer: (c), already supported by the due schedule report (the discount dates and percentages from the payment term are shown, never posted).
- Recommendation: (a), with the discount account and a tax-correction rule named by the chartered accountant; build only after the tax treatment of the discount (GST value adjustment) is confirmed.

## A-1001 Posting dunning fees and interest (FI-082)
- Type: hard-to-reverse accounting and statutory content (interest and fee rates, and their GST treatment).
- Decision needed: whether a dunning run may post the fee or interest it computes.
- Options: (a) never post; the notice only states the amount (built: fi.dunning.compute_interest records interest on the notice, posts nothing); (b) post fee and interest as a receivable on release of the notice; (c) post only on a second approval per notice.
- Default: (a).
- Recommendation: (c), after the finance owner supplies the rates and the GST treatment. No rate ships with the product.

## A-1002 Widening the G/L account code (FI-002)
- Type: hard-to-reverse (schema and hash-chained ledger change).
- Decision needed: the account code is CHAR(6) with CHECK ^[1-5][0-9]{5}$ in the ledger and in the hash chain. A longer code (for example 8 to 10 characters) changes the stored form of every entry and the hash input.
- Options: (a) keep six digits and use the account alias master (built, FI-002) for legacy, group and country numbers; (b) widen the column with a migration that keeps the hash of existing entries valid by hashing the six-digit form; (c) widen and re-chain the ledger.
- Default: (a).
- Recommendation: (a) unless a migration source has account numbers that cannot be mapped.

## A-1003 Depreciation to Controlling (CO-070)
- Type: hard-to-reverse accounting design (changes what Controlling shows as cost and may double count against the FI expense).
- Decision needed: whether a depreciation run also writes an actual to the cost centre of the asset, and whether FI-CO reconciliation then expects it.
- Technical note: fi cannot depend on co (module graph); the design is an interface in fi.api implemented in co, behind a flag fi.asset.dep_to_co, off by default. Not built.
- Options: (a) no CO actual from depreciation (current); (b) one actual per asset and run, statistical for the reconciliation; (c) real actual with the reconciliation including depreciation.
- Default: (a). Recommendation: (c) with the reconciliation tolerance set to zero for depreciation.
