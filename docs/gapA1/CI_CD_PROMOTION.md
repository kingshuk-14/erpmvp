# Release pipeline and promotion between environments (PLATFORM-080)

Status: design and checklist. The repository pipeline `.github/workflows/ci.yml` exists; **there is no record that it has run green** (docs/KNOWN_LIMITATIONS.md: `mvn verify` has never run, Helm and Terraform never run). This wave does not claim otherwise and adds no workflow that could not be tested here. Creating the environments, the registry and the deployment credentials is the owner's decision (A-1203 in PEOPLE_PLATFORM_APPROVALS.md).

## Pipeline (one artifact, promoted, never rebuilt)
1. Pull request: unit and architecture tests (`mvn verify`), frontend `vitest` and `vite build`, `gen-openapi` drift check, migration check (`db-tests/flyway-all.sh` against PostgreSQL 16).
2. Merge to main: build the container image once, tag it with the commit; SBOM and dependency scan; push to the registry.
3. Deploy to TEST automatically (`helm upgrade --install`); smoke test = `ops/healthcheck.sh` + `ops/edge-check.sh`; Playwright smoke; `ops/load-test.mjs` on the nightly schedule against TEST data volume.
4. Promote to PRE-PROD and PROD by a manual approval of the same image tag (GitHub environment protection or equivalent). Configuration differs by values file, never by code.
5. Rollback: `helm rollback` is safe only for expand-only migrations (docs/DEPLOYMENT.md); otherwise restore (docs/gapA1/DR_RUNBOOK.md).

## Rules that keep promotion safe
- Migrations are additive within a release (expand), destructive ones go in a later release (contract).
- Configuration is data (Admin Console > Module configuration) and travels by the configuration transport, not by the image.
- Secrets come from the secret store; the pipeline holds only deploy credentials with the least rights.

## What is still needed before this row can close
A first green run of step 1 on a real runner, the registry and three environments, and one recorded promotion. Until then the row stays open.
