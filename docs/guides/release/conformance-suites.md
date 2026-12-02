---
description: Run the protocol and runtime conformance suites to see what is accepted.
---

# 16. The conformance suites

## Install

1. Nothing: the upstream schemas and cases are vendored under `contract/`.

## Use

1. Read [A2UI Conformance Status](../../reference/a2ui-conformance.md) for what is implemented and which upstream cases are known to fail.
2. When a change makes a known-failing case pass, or a passing case fail, update `contract/a2ui-conformance/known-failures.json` in the same change; every entry names its issue.

## Test

1. Validate the wire envelopes against the vendored draft schemas:

    ```bash
    make test-conformance
    ```

2. Run upstream's v1.0 cases against the runtime:

    ```bash
    make test-a2ui-conformance
    ```

3. A pass means every case passed or is listed as a known failure. A listed case that now passes fails the run too, so the list cannot go stale.
4. Before a pull request, run `make verify`: the guards and their self-tests, the catalog documentation gate, the CI test list and both suites. It does not run `make lint-android`, `make catalog-skills-check` or `make docs-check`; run those separately.

    ```bash
    make verify
    ```

---

