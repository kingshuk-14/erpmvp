# Evidence template (WP-17)

Every work package, and every change that claims something works, fills in one block like this and puts it in the pull request and in the work package's section of `STATUS.md`. A claim without a block is not evidence.

## Rules

1. **Say which harness.** Two kinds of evidence exist and they are never mixed:
   - *Real*: `mvn verify` (Spring, Spring Security, Jackson, Flyway on boot, the pgjdbc driver, Testcontainers) and a running stack. **Nothing in this repository has produced this kind yet** (Maven Central was unreachable; see `MVN_FIRST_RUN.md`).
   - *Stand-in*: `backend/standin` (javac against hand-written stubs, a mini JUnit runner, an in-memory HTTP server), `backend/db-tests/*.sh` (real PostgreSQL 16 through a psql session bridge, not the pgjdbc driver) and the Playwright suites against the in-memory harness. Always write "stand-in" and never "verification" for it.
2. **State what was not run.** At minimum: Maven, Spring wiring and Spring Security, Jackson serialisation, Flyway on boot, the pgjdbc driver, and any suite you did not re-run on this commit.
3. **Use a commit that exists.** The commit hash, not a branch name. If the working tree had uncommitted changes say so.
4. **Paste output, not a verdict.** A short excerpt of the real output (counts, the failing line if any), not "all green".
5. **Acceptance against evidence.** For each acceptance criterion of the work package, name the test or run that shows it. A criterion with no evidence is listed as a gap, not omitted.
6. **Banned wording.** Do not write that something "passes" or is "verified" on an "offline", "stub" or "dev" harness. `deploy/lint/wording-lint.sh` fails the build on those phrases. Write: "passes on the stand-in harness; not run under Maven/Spring".

## Block to copy

```
### Evidence: <work package or change>

- **Commit:** `<40-character hash>` (working tree clean | dirty: <why>)
- **Command:** `<the exact command line, including OUT, DB_SUFFIX and any flag turned on>`
- **Environment:** <OS>, JDK <version>, PostgreSQL <version>, Node <version>; harness: stand-in | real; flags switched on and where (test environment only)
- **Output excerpt:**

      <the counts line(s) and anything that failed, copied from the run>

- **Acceptance vs evidence:**

  | Acceptance criterion | Evidence (test or run) | Result |
  |---|---|---|
  | <criterion from the spec> | <class or script and step> | pass / fail / not run |

- **Known gaps:** <what this run cannot show: at least Maven, Spring wiring, Jackson, pgjdbc, Flyway on boot, plus anything not re-run>
- **Rollback:** <one sentence, or "not applicable">
```

## Producing it

`backend/db-tests/pilot-scenarios.sh` writes a prefilled block for the six pilot scenarios to `$OUT/regression/pilot-scenarios.evidence.md` (commit, command, environment, output excerpt and the standing known gaps). Copy it, add the acceptance table and any gaps specific to your change. CI keeps the same files as the `pilot-scenarios` artifact of every run.
