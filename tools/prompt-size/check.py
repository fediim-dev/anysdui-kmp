"""Offline, zero-spend size check of the Direct JSON agent prompt (#350, RD-28; profiles #354).

For every vendored catalog it renders upstream's Direct JSON system prompt (the locked `a2ui-agent-sdk` of
`tools/catalog-skills`) twice over: with the catalog schema and with the catalog's generation profile
(`<slug>.generation-profile.json`), each once without and once with the catalog's examples, and estimates tokens as
characters / 4. It prints every row and exits 1 when a judged row is over the budget. The judged rows are the profile
rows of the basic and Material 3 catalogs (the operator's decision of 2026-10-17 on #354); every other row is
reported, not judged, as is the total. The budget is the integer in `tools/prompt-size/budget.txt`, which the
Kotlin check `PromptSizeBudgetTest` reads too. A profile is never validated against its examples (RFC-0003 §12.3).

Usage (from the repository root):
    uv run --project tools/catalog-skills --locked python tools/prompt-size/check.py [--budget N] [--self-test]
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "catalog-skills"))

from a2ui.inference_formats.direct_json import DirectJsonFormat  # noqa: E402
from generate import load_catalog, load_examples, load_profile, restore_envelope_keys  # noqa: E402

CATALOG_DIR = ROOT / "contract" / "catalogs"
BUDGET_FILE = ROOT / "tools" / "prompt-size" / "budget.txt"
SUM_LABEL = "sum of every catalog's prompt"
ROLE = "You are an assistant that answers with A2UI user interfaces."
JUDGED_SLUGS = ("compose-foundation", "compose-material3")
PROFILE_SUFFIX = ".generation-profile.json"

Row = tuple[str, bool, bool, int, int]  # slug, profile, with examples, characters, estimated tokens


def read_budget() -> int:
    """The per-prompt token budget: the one integer in `budget.txt`."""
    return int(BUDGET_FILE.read_text(encoding="utf-8").strip())


def estimate_tokens(text: str) -> int:
    """Characters / 4: an estimate, the method `tools/catalog-skills` uses for its skills."""
    return len(text) // 4


def render(slug: str, profile: bool, with_examples: bool) -> str:
    """Upstream's system prompt for one catalog or its generation profile: role, workflow rules, schema, examples as asked.

    SDK 0.10.0 has no one-call system prompt: this is `ROLE` plus `DirectJsonPromptGenerator.generate()`, which
    ends with the examples when the format holds any. A profile is not a catalog: its examples are never validated
    against it (RFC-0003 §12.3), and the SDK does not validate examples when it renders a prompt. A profile loads
    through `load_profile`, which masks its `@` envelope keys for the SDK; they are restored in the returned text.
    """
    path = CATALOG_DIR / (f"{slug}{PROFILE_SUFFIX}" if profile else f"{slug}-catalog.json")
    examples = load_examples(CATALOG_DIR, slug) if with_examples else None
    if profile:
        fmt = DirectJsonFormat([load_profile(path, CATALOG_DIR)], examples=examples)
        return f"{ROLE}\n\n{restore_envelope_keys(fmt.prompt_generator.generate())}"
    fmt = DirectJsonFormat([load_catalog(path, CATALOG_DIR)], examples=examples)
    return f"{ROLE}\n\n{fmt.prompt_generator.generate()}"


def measure() -> list[Row]:
    """Every row: for each vendored catalog, sorted by slug, the catalog then its profile, each without then with examples."""
    rows = []
    for path in sorted(CATALOG_DIR.glob("*-catalog.json")):
        slug = path.name.removesuffix("-catalog.json")
        for profile in (False, True):
            for with_examples in (False, True):
                text = render(slug, profile, with_examples)
                rows.append((slug, profile, with_examples, len(text), estimate_tokens(text)))
    return rows


def judged(slug: str, profile: bool) -> bool:
    """The profile rows of the basic and Material 3 catalogs are judged against the budget."""
    return profile and slug in JUDGED_SLUGS


def report(rows: list[Row], budget: int) -> list[str]:
    """Prints the table and returns the judged rows over [budget]."""
    over = []
    print(f"{'catalog':<24} {'kind':<8} {'examples':<9} {'chars':>8} {'~tokens':>8}  budget {budget}")
    for slug, profile, with_examples, chars, tokens in rows:
        examples = "with" if with_examples else "without"
        if not judged(slug, profile):
            verdict = "reported"
        elif tokens > budget:
            verdict = "over"
            over.append(f"{slug} profile ({examples} examples): ~{tokens} tokens")
        else:
            verdict = "ok"
        print(f"{slug:<24} {'profile' if profile else 'catalog':<8} {examples:<9} {chars:>8} {tokens:>8}  {verdict}")
    for profile in (False, True):
        for with_examples in (False, True):
            total = sum(r[4] for r in rows if r[1] == profile and r[2] == with_examples)
            print(
                f"{SUM_LABEL:<24} {'profile' if profile else 'catalog':<8} "
                f"{'with' if with_examples else 'without':<9} {'':>8} {total:>8}  reported, not judged"
            )
    return over


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--budget", type=int, default=None, help="largest allowed estimate per judged prompt (default: budget.txt)")
    parser.add_argument("--self-test", action="store_true", help="check that a budget of 1 fails, then exit")
    args = parser.parse_args()
    rows = measure()
    if args.self_test:
        if not report(rows, budget=1):
            print("self-test FAILED: a budget of 1 token reported nothing over it", file=sys.stderr)
            return 1
        print("self-test passed: a budget of 1 token is reported as exceeded")
        return 0
    budget = args.budget if args.budget is not None else read_budget()
    over = report(rows, budget)
    if over:
        print(f"prompt-size-check FAILED (at most {budget} prompt tokens per judged row; budget in tools/prompt-size/budget.txt):\n  " + "\n  ".join(over), file=sys.stderr)
        return 1
    print("prompt-size-check passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
