/** Pure helpers of the Ind AS / US GAAP reconciliation page (FI-006), unit tested. */
export function reconSummary(r) {
  return {
    differing: r.rows.filter((x) => x.difference !== 0).length,
    // the difference of each account must be exactly the one-ledger adjustments: indAsOnly - usGaapOnly
    consistent: r.rows.every((x) => x.difference === x.indAsOnly - x.usGaapOnly && x.indAs === x.common + x.indAsOnly && x.usGaap === x.common + x.usGaapOnly),
  };
}
