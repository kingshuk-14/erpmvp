# QM approvals raised in wave 9b (A-920 to A-939)

Each item names the default that is in use meanwhile. Every default is behind a flag or is configuration data that ships empty. Nothing here changes posting or stock. All data below that is shipped is labelled DEMO and fictional.

## A-920 Skip-lot and dynamic modification policy
- Type: Policy (quality) and customer data.
- Decision: which rules reduce or tighten inspection by supplier quality score, the score window, the minimum number of lots before a score counts, and whether a SKIP level (inspect every Nth receipt) is allowed at all.
- Options: (a) no dynamic modification (every receipt is inspected per its plan); (b) tightened and normal only; (c) tightened, normal, reduced and skip.
- Default in use: (a). `qm.dynmod.enabled` is false. Rules are DYNMOD documents the customer creates; none ships except a labelled demo rule in `ops/demo/qm-demo-data.mjs`. Too little history gives NORMAL.
- Recommendation: (b) first, then (c) per strategic supplier after two quarters of scorecard data. A SKIP rule needs skipEvery of 2 or more.

## A-921 Sample-size table content
- Type: Customer data / regulatory.
- Decision: the sample-size and acceptance tables (standard, edition, inspection level) the customer's quality authority uses.
- Options: (a) the customer supplies its tables as SAMPLETABLE documents; (b) fixed or percent samples only.
- Default in use: (b) is always available. The product ships no table (no statutory or standard constants in code). A plan with sample type TABLE and no active table inspects the whole lot, with a note on the lot.
- Recommendation: (a). The customer loads and activates its tables before go-live. Demo table values are invented.

## A-922 SPC rule-set standard
- Type: Policy (quality).
- Decision: which run, trend and alternation rules signal an out-of-control chart (for example the Nelson or the Western Electric style).
- Options: (a) the existing `qm.spc.rules` setting; (b) a named SPC_RULESET reference document chosen per parameter or by `qm.spc.ruleset`.
- Default in use: (a). A named set that is missing or inactive refuses (fail closed). Two demo sets, DEMO-NELSON-STYLE and DEMO-WE-STYLE, are shipped as labelled demo data, not as a standard.
- Recommendation: (b), with the set the customer's quality manual names.

## A-923 Supplier claim: return-to-vendor stock movement and credit-note posting
- Type: Accounting and stock policy (touches MM and FI).
- Decision: whether a settled supplier claim moves stock (return to vendor), posts a credit note or a debit memo, or accrues a receivable.
- Options: (a) record only; (b) return-to-vendor movement through MM; (c) (b) plus a vendor credit note through FI.
- Default in use: (a). The claim (SUPCLAIM: draft, submitted, settled, declined, cancelled) moves no stock and posts nothing. The ledger is identical with and without claims (tested).
- Recommendation: (b) as the next step, owned by MM; (c) after Finance names the accounts and the tax treatment.

## A-924 Automatic non-conformance report on reject
- Type: Process policy.
- Decision: whether a usage decision of reject opens the NCR itself.
- Options: (a) a person raises it from the lot; (b) automatic.
- Default in use: (a). `qm.decision.auto_ncr` is false. When on, the lot carries the NCR and the manual flow refuses a second one.
- Recommendation: (b) for goods-receipt lots, once the quality team has an owner for new reports.

## A-925 Certificate PDF as a controlled document
- Type: Legal / compliance (relates to A-22).
- Decision: whether the certificate PDF may be handed to customers as the certificate of record, and whether an electronic signature is needed.
- Options: (a) the PDF is a print of the sealed record and says so; (b) a qualified or advanced e-signature through a provider.
- Default in use: (a). The PDF prints the seal, a REVOKED watermark where revoked, and states that it is not an electronic signature.
- Recommendation: (a) for UAT; decide (b) with Legal per customer contract.

## A-926 Vision inspection provider
- Type: Vendor / external service (relates to A-30 and A-506).
- Decision: whether to connect a camera or vision provider and which.
- Options: (a) stub provider only; (b) one named provider.
- Default in use: (a). QM-007 keeps the provider seam. The pages say plainly that no image analysis happens.
- Recommendation: decide after UAT; (a) is honest for the pilot.

## A-927 Language-model clustering of warranty claims
- Type: Vendor / data protection (relates to A-10).
- Decision: whether claim text may be sent to a language-model service for root-cause clustering.
- Options: (a) statistical keyword grouping inside the system; (b) an external language model.
- Default in use: (a). TF-IDF with cosine similarity and a configurable stop-word list (`qm.nlp.stopwords`). No claim text leaves the system.
- Recommendation: (a) for the pilot; revisit with real claim volumes.

## A-928 Warranty accrual
- Type: Accounting (relates to A-324).
- Decision: whether warranty cost is accrued in the ledger.
- Options: (a) analysis only; (b) provision posting.
- Default in use: (a). The analysis counts claims and sums the remedy costs entered on them, per currency; it is not an accrual.
- Recommendation: (a) until Finance defines the provision method.

## A-929 Instrument lockout from QM
- Type: Process policy (touches PM).
- Decision: whether QM may lock an instrument out manually (today lockout follows a failed calibration record only).
- Options: (a) as today; (b) a manual lockout through the PM asset register.
- Default in use: (a). No SPI method exists for (b), so it was not built.
- Recommendation: (b) when PM adds the method.
