# AI egress policy (WP-12, approval A-62)

Status: enforced in code and tested (`AiEgressPolicyTest`, 7 tests, stand-in harness). The policy is **deployment configuration**: it cannot be changed from the Admin Console.

## Rules

| Rule | Where it is enforced |
|---|---|
| Nothing leaves the network by default. The built-in assistant is local; an external provider is used only if an administrator created it, enabled it and gave it a data class. | `AiRouter` (default-deny, unchanged) |
| **BUSINESS_DATA** may go to **one** external provider. At most one provider can be enabled at a time. | `AiAdminService.setEnabled` |
| **PERSONAL_DATA** (tool results of the `hcm` module) and **FINANCIAL_DATA** (`fi`, `co`) are **blocked**: a provider cannot be saved with, or enabled for, either class, and a call that would carry one is refused before anything is built or sent, even if a provider row was edited in the database. | `AiAdminService.saveProvider/setEnabled` and `AiEgress.call` (policy check first) |
| The only way to allow a blocked class is the deployment setting `AI_EGRESS_OVERRIDE_DATA_CLASSES` (e.g. `PERSONAL_DATA`). It is written to the log at every start-up (`AI EGRESS POLICY OVERRIDE ACTIVE`), shown in the Admin Console as an amber "OVERRIDE ACTIVE" badge, appears as `POLICY OVERRIDE` in the audit entry of the provider change and of every external call that relies on it. An override of one class does not open the other. | `AiEgressPolicy` |
| Plain `http://` only for a loopback or private-network endpoint: IP literals in 127/8, `::1`, 10/8, 172.16/12, 192.168/16, fc00::/7, the name `localhost`, or a host name listed in `AI_EGRESS_PRIVATE_HTTP_HOSTS` (a name cannot be proven private without a lookup, so it is listed, never guessed). Everything else needs `https://`. | `AiEgressPolicy.endpointProblem` |
| Redaction is **best effort, not a control**. The Admin Console says so next to the rules. It never turns a blocked class into an allowed one. | UI label from `AiEgressPolicy.REDACTION_LABEL` |
| Network level second lock: the Helm NetworkPolicy allows AI egress only to the CIDRs listed in `networkPolicy.ai.cidrs`, and only when `networkPolicy.ai.egress=true`. | `deploy/helm/alphavyne/templates/networkpolicy.yaml` |

## What this policy does not do

- It classifies by the **module that owns a tool**, not by inspecting content: free text typed into a prompt is BUSINESS_DATA by definition and may contain personal data. Users must be told not to type personal data into the assistant.
- It does not verify what a provider does with the data (retention, training, sub-processors). Choosing the one provider is a Legal/DPDP decision (A-23, open).
- A deployment that sets the override accepts that responsibility; the audit trail is the evidence.

## Operating it

- Check: Admin Console, AI settings, "Egress policy" card: allowed and blocked classes and whether an override is active.
- Evidence of use: audit actions `EXTERNAL_CALL`, `EXTERNAL_CALL_DENIED`, `PROVIDER_CREATED/CHANGED/ENABLED/DISABLED`.
- To rehearse: configure a provider for BUSINESS_DATA, ask the copilot a question that calls an HR tool: the call is refused with "Nothing was sent".
