"""Rewrite links after whole docs pages moved (#1420; reused by #1421 and #1422).

Run after `git mv`, from inside the repository:
    python3 tools/docs-move/rewrite_links.py [--dry-run] [--self-test] [--split OLD] OLD[#anchor]=NEW[#anchor] ...

OLD and NEW are paths relative to `docs/`. A link to `OLD#a` uses the key `OLD#a` when one exists, otherwise the key
`OLD` (keeping `#a`). Tracked UTF-8 files are scanned; `.fediim/`, `*ai-context.md`, `llms.txt` and this script are skipped.
- `docs/**/*.md`, outside fenced code: relative Markdown link targets are rewritten. A page that moved (a key without
  anchor) has its own links resolved from its OLD directory and made relative to its NEW directory again.
- `--split OLD` (repeatable): OLD was split into several NEW pages and no longer exists. Each NEW page in OLD's entries
  has OLD as its origin directory; a pure `#a` link in it is looked up as `OLD#a` and re-pointed at the page that
  now holds it (a bare page for a page-title anchor, unchanged when it is the same page). An `OLD#a` link or token
  with no exact key is a missing target (exit 1; no plain-key fallback). A NEW page that is also the target of a
  whole-page move of another OLD is a usage error (exit 2). A NEW page in the entries of two or more `--split` OLDs
  has all of them as origins (they must share one directory, else exit 2): a pure `#a` link needs an exact `OLD#a`
  key in exactly one origin; none is a missing target and two or more is ambiguous (both exit 1).
- Every file: literal `docs/OLD` tokens (bare, in backticks, `../docs/...`, `blob/main/docs/...`) are rewritten; a
  `#anchor` or `:line` suffix is kept.
Prints `file:line old -> new` per change. Exit 0 ok, 1 a target does not exist (nothing written), 2 usage error.
"""

from __future__ import annotations

import argparse
import contextlib
import io
import posixpath
import re
import subprocess
import sys
import tempfile
from pathlib import Path

Key = tuple[str, str | None]  # path relative to docs/, anchor
SCHEME = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.-]*:")
LINK = re.compile(r"(\]\()([^)\s]+)")


def split_anchor(text: str) -> Key:
    path, _, anchor = text.partition("#")
    return path, (anchor or None)


def parse_pairs(pairs: list[str]) -> dict[Key, Key]:
    moves: dict[Key, Key] = {}
    for pair in pairs:
        old, sep, new = pair.partition("=")
        if not sep or not old or not new:
            raise ValueError(f"expected OLD[#anchor]=NEW[#anchor], got {pair!r}")
        moves[split_anchor(old)] = split_anchor(new)
    return moves


def lookup(moves: dict[Key, Key], path: str, anchor: str | None, split: frozenset[str] = frozenset()) -> Key | None:
    """New (path, anchor) for a reference to `path#anchor`, or None when the map does not touch it.

    Raises KeyError for `path#anchor` when `path` is a split page and the map has no exact key for it.
    """
    if (path, anchor) in moves:
        return moves[(path, anchor)]
    if path in split and anchor is not None:
        raise KeyError(f"{path}#{anchor}")
    if (path, None) in moves:
        new_path, new_anchor = moves[(path, None)]
        return new_path, anchor or new_anchor
    return None


def tracked_files(root: Path) -> list[str]:
    out = subprocess.run(
        ["git", "ls-files", "-z"], cwd=root, check=True, capture_output=True, text=True
    ).stdout
    skipped = ("llms.txt", "ai-context.md")
    return [
        f
        for f in out.split("\0")
        if f
        and not f.startswith((".fediim/", "tools/docs-move/"))
        and not f.endswith(skipped)
    ]


def run(root: Path, moves: dict[Key, Key], dry_run: bool, split: frozenset[str] = frozenset()) -> int:
    # new repo path -> old repo path, for pages that moved as a whole
    moved = {f"docs/{n}": f"docs/{o}" for (o, a), (n, _) in moves.items() if a is None and o not in split}
    origins: dict[str, list[str]] = {}
    for (o, _), (n, _) in moves.items():
        if o in split and f"docs/{o}" not in origins.setdefault(f"docs/{n}", []):
            origins[f"docs/{n}"].append(f"docs/{o}")
    if set(moved) & set(origins):
        print(f"usage error: {sorted(set(moved) & set(origins))} is both a move target and a split target", file=sys.stderr)
        return 2
    for page, olds in origins.items():
        if len({posixpath.dirname(o) for o in olds}) > 1:
            print(f"usage error: {page} has split origins in different directories: {olds}", file=sys.stderr)
            return 2
    moved.update({page: olds[0] for page, olds in origins.items()})
    old_paths = sorted({re.escape(o) for o, _ in moves}, key=len, reverse=True)
    token = re.compile(r"(?<![\w.-])docs/(" + "|".join(old_paths) + r")(?:#([\w-]+))?(?![\w])")
    writes: dict[str, str] = {}
    missing: list[str] = []
    report: list[str] = []

    for rel in tracked_files(root):
        try:
            text = (root / rel).read_bytes().decode("utf-8")
        except UnicodeDecodeError:
            continue
        is_doc_md = rel.startswith("docs/") and rel.endswith(".md")
        is_md = rel.endswith(".md")
        old_dir = posixpath.dirname(moved.get(rel, rel))
        new_dir = posixpath.dirname(rel)
        in_fence = False
        out_lines: list[str] = []
        for number, line in enumerate(text.splitlines(keepends=True), 1):
            if is_md and line.lstrip().startswith(("```", "~~~")):
                in_fence = not in_fence
            if in_fence or (is_md and line.lstrip().startswith(("```", "~~~"))):
                out_lines.append(line)
                continue

            def fix_link(m: re.Match[str]) -> str:
                if m.string.count("`", 0, m.start()) % 2:  # inside an inline code span
                    return m.group(0)
                target = m.group(2)
                if target.startswith("#") and rel in origins and len(target) > 1:
                    hits = [(o, moves[(o[5:], target[1:])]) for o in origins[rel] if (o[5:], target[1:]) in moves]
                    if len(hits) != 1:
                        why = "no anchor map entry" if not hits else "ambiguous: " + ", ".join(f"{o[5:]}#{target[1:]}" for o, _ in hits)
                        missing.append(f"{rel}:{number} {target} -> {origins[rel][0][5:]}#{target[1:]} ({why})")
                        return m.group(0)
                    found = hits[0][1]
                    if found is None or found[0] == rel[5:]:
                        return m.group(0)
                    new_target = posixpath.relpath(f"docs/{found[0]}", new_dir or ".") + (f"#{found[1]}" if found[1] else "")
                    report.append(f"{rel}:{number} {target} -> {new_target}")
                    return m.group(1) + new_target
                if SCHEME.match(target) or target.startswith(("#", "/")):
                    return m.group(0)
                path, anchor = split_anchor(target)
                if not path:
                    return m.group(0)
                # Resolve from the page's OLD directory first. A moved page's link counts as already
                # rewritten (a re-run) only when it does not resolve from there but does from the
                # new directory, so a same-named file in the new folder never captures the link.
                resolved = posixpath.normpath(posixpath.join(old_dir, path))
                try:
                    found = lookup(moves, resolved[5:], anchor, split) if resolved.startswith("docs/") else None
                except KeyError as e:
                    missing.append(f"{rel}:{number} {target} -> {e.args[0]} (no anchor map entry)")
                    return m.group(0)
                if found is None and rel not in moved:
                    return m.group(0)
                if (
                    rel in moved
                    and found is None
                    and not (root / resolved).exists()
                    and (root / posixpath.normpath(posixpath.join(new_dir, path))).exists()
                ):
                    return m.group(0)
                final = f"docs/{found[0]}" if found else resolved
                final_anchor = found[1] if found else anchor
                if not (root / final).exists():
                    missing.append(f"{rel}:{number} {target} -> {final} (missing)")
                    return m.group(0)
                new_target = posixpath.relpath(final, new_dir or ".") + (f"#{final_anchor}" if final_anchor else "")
                if new_target != target:
                    report.append(f"{rel}:{number} {target} -> {new_target}")
                return m.group(1) + new_target

            if is_doc_md:
                line = LINK.sub(fix_link, line)

            def fix_token(m: re.Match[str]) -> str:
                try:
                    found = lookup(moves, m.group(1), m.group(2), split)
                except KeyError as e:
                    missing.append(f"{rel}:{number} {m.group(0)} -> {e.args[0]} (no anchor map entry)")
                    return m.group(0)
                if found is None:
                    return m.group(0)
                if not (root / "docs" / found[0]).exists():
                    missing.append(f"{rel}:{number} {m.group(0)} -> docs/{found[0]} (missing)")
                    return m.group(0)
                new = f"docs/{found[0]}" + (f"#{found[1]}" if found[1] else "")
                report.append(f"{rel}:{number} {m.group(0)} -> {new}")
                return new

            out_lines.append(token.sub(fix_token, line))
        new_text = "".join(out_lines)
        if new_text != text:
            writes[rel] = new_text

    print("\n".join(report))
    if missing:
        print("\n".join(missing), file=sys.stderr)
        return 1
    if not dry_run:
        for rel, new_text in writes.items():
            (root / rel).write_bytes(new_text.encode("utf-8"))
    print(f"{'would change' if dry_run else 'changed'} {len(writes)} files", file=sys.stderr)
    for rel in sorted(writes):
        print(f"FILE {rel}", file=sys.stderr)
    return 0


def split_self_test(write, read) -> None:
    """Fixtures for `--split big.md` (big.md was split into sub/b.md and sub/c.md); own temp repo."""
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        write(root, "docs/other.md", "[1](big.md#x) [2](big.md) [3](sub/b.md)\n")
        write(root, "docs/sub/b.md", "[r](other.md) [a](#x) [b](#y) [t](#t)\n")
        write(root, "docs/sub/c.md", "[d](#t) [e](#x)\n")
        write(root, "README.md", "docs/big.md#x and docs/big.md\n")
        write(root, "docs/code.md", "`[l](big.md#nope)` and [1](big.md#x)\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        pairs = ["big.md=sub/b.md", "big.md#y=sub/b.md#y", "big.md#t=sub/b.md", "big.md#x=sub/c.md#x"]
        moves = parse_pairs(pairs)
        split = frozenset({"big.md"})
        files = ["docs/other.md", "docs/sub/b.md", "docs/sub/c.md", "docs/code.md", "README.md"]
        before = {f: read(root, f) for f in files}

        both = parse_pairs(pairs + ["old2.md=sub/b.md"])
        assert run(root, both, dry_run=False, split=split) == 2, "move target that is also a split target"
        assert all(read(root, f) == before[f] for f in files), "usage error wrote"

        write(root, "docs/bad.md", "[n](big.md#nope)\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        assert run(root, moves, dry_run=False, split=split) == 1, "unknown OLD#anchor must exit 1"
        assert all(read(root, f) == before[f] for f in files), "missing target wrote"
        (root / "docs/bad.md").unlink()
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)

        assert run(root, moves, dry_run=False, split=split) == 0
        assert read(root, "docs/sub/b.md") == "[r](../other.md) [a](c.md#x) [b](#y) [t](#t)\n", read(root, "docs/sub/b.md")
        assert read(root, "docs/sub/c.md") == "[d](b.md) [e](#x)\n", read(root, "docs/sub/c.md")
        assert read(root, "docs/other.md") == "[1](sub/c.md#x) [2](sub/b.md) [3](sub/b.md)\n", read(root, "docs/other.md")
        assert read(root, "docs/code.md") == "`[l](big.md#nope)` and [1](sub/c.md#x)\n", read(root, "docs/code.md")
        assert read(root, "README.md") == "docs/sub/c.md#x and docs/sub/b.md\n", read(root, "README.md")

        after = {f: read(root, f) for f in files}
        assert run(root, moves, dry_run=False, split=split) == 0
        assert all(read(root, f) == after[f] for f in files), "second split run changed files"


def merge_self_test(write, read) -> None:
    """Fixtures for two `--split` OLDs (a.md, z.md) merged into m.md; own temp repo."""
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        write(root, "docs/m.md", "[x](#x) [z](#z)\n")
        write(root, "docs/o.md", "[1](z.md#k) [2](z.md) [3](a.md#x)\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        pairs = ["a.md=m.md", "z.md=m.md", "a.md#x=m.md#x", "z.md#z=m.md#z", "z.md#k=m.md#kk"]
        split = frozenset({"a.md", "z.md"})
        assert run(root, parse_pairs(pairs), dry_run=False, split=split) == 0
        assert read(root, "docs/m.md") == "[x](#x) [z](#z)\n", read(root, "docs/m.md")
        assert read(root, "docs/o.md") == "[1](m.md#kk) [2](m.md) [3](m.md#x)\n", read(root, "docs/o.md")
        after = read(root, "docs/o.md")
        assert run(root, parse_pairs(pairs), dry_run=False, split=split) == 0
        assert read(root, "docs/o.md") == after, "second merged run changed files"
        write(root, "docs/m.md", "[x](#x) [q](#q)\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        assert run(root, parse_pairs(pairs + ["a.md#q=m.md#q", "z.md#q=m.md#q"]), dry_run=False, split=split) == 1, "ambiguous #q must exit 1"
        assert run(root, parse_pairs(pairs), dry_run=False, split=split) == 1, "unkeyed #q must exit 1"
        write(root, "docs/sub/n.md", "[x](#x)\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        assert run(root, parse_pairs(["a.md=sub/n.md", "sub/z.md=sub/n.md", "a.md#x=sub/n.md#x"]), dry_run=False,
                   split=frozenset({"a.md", "sub/z.md"})) == 2, "origins in different directories must exit 2"


def self_test() -> int:
    def write(root: Path, rel: str, text: str) -> None:
        (root / rel).parent.mkdir(parents=True, exist_ok=True)
        (root / rel).write_text(text, encoding="utf-8")

    def read(root: Path, rel: str) -> str:
        return (root / rel).read_text(encoding="utf-8")

    # The fixtures' change reports are noise here; only the pass line is printed.
    with tempfile.TemporaryDirectory() as tmp, contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
        root = Path(tmp)
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        # moved: old.md -> sub/new.md, other.md -> sub/other2.md (files already at the new place, old links inside)
        write(root, "docs/sub/new.md", "[s](stay.md) [o](other.md#x) [i](#top) [w](https://e.com/old.md)\n")
        write(root, "docs/sub/other2.md", "[n](old.md)\n")
        write(root, "docs/stay.md",
              "[a](old.md) [b](old.md#sec) [c](old.md#special) [d](https://x/old.md) [e](#old.md) [f](mydocs/old.md)\n"
              "```\n[g](old.md) docs/old.md\n```\n")
        write(root, "README.md",
              "see docs/old.md:27 and `docs/old.md#a` and ../docs/old.md; mydocs/old.md gradle-old.md\n")
        write(root, ".fediim/x.md", "docs/old.md\n")
        write(root, "docs/ai-context.md", "docs/old.md\n")
        write(root, "llms.txt", "docs/old.md\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        pairs = ["old.md=sub/new.md", "other.md=sub/other2.md", "old.md#special=sub/other2.md#z"]
        moves = parse_pairs(pairs)
        before = {f: read(root, f) for f in ["README.md", "docs/stay.md", "docs/sub/new.md"]}

        assert run(root, moves, dry_run=True) == 0
        assert all(read(root, f) == t for f, t in before.items()), "dry-run wrote"

        assert run(root, moves, dry_run=False) == 0
        stay = read(root, "docs/stay.md")
        assert "[a](sub/new.md)" in stay and "[b](sub/new.md#sec)" in stay, stay
        assert "[c](sub/other2.md#z)" in stay, stay
        assert "https://x/old.md" in stay and "(#old.md)" in stay and "mydocs/old.md" in stay, stay
        assert "[g](old.md) docs/old.md" in stay, "fenced code touched"
        new = read(root, "docs/sub/new.md")
        assert "[s](../stay.md)" in new and "[o](other2.md#x)" in new, new
        assert "(#top)" in new and "https://e.com/old.md" in new, new
        assert "[n](new.md)" in read(root, "docs/sub/other2.md")
        readme = read(root, "README.md")
        assert "docs/sub/new.md:27" in readme and "`docs/sub/new.md#a`" in readme, readme
        assert "../docs/sub/new.md;" in readme, readme
        assert "mydocs/old.md gradle-old.md" in readme, readme
        for f in [".fediim/x.md", "docs/ai-context.md", "llms.txt"]:
            assert read(root, f) == "docs/old.md\n", f

        after = {f: read(root, f) for f in before}
        assert run(root, moves, dry_run=False) == 0
        assert all(read(root, f) == after[f] for f in after), "second run changed files (not idempotent)"

        assert run(root, parse_pairs(["stay.md=gone.md"]), dry_run=True) == 1, "missing target must exit 1"
        for bad in (["noequals"], []):
            try:
                main(bad)
            except SystemExit as e:
                assert e.code == 2, e.code
            else:
                raise AssertionError(f"{bad} must exit 2")

        # A same-named file in the new folder must not capture a moved page's link (PR #1426 review).
        write(root, "docs/index.md", "# home\n")
        write(root, "docs/ref/index.md", "# ref\n")
        write(root, "docs/ref/a.md", "[home](index.md)\n")
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        capture = parse_pairs(["a.md=ref/a.md"])
        assert run(root, capture, dry_run=False) == 0
        assert read(root, "docs/ref/a.md") == "[home](../index.md)\n", read(root, "docs/ref/a.md")
        assert run(root, capture, dry_run=False) == 0
        assert read(root, "docs/ref/a.md") == "[home](../index.md)\n", "second run changed the capture case"
        split_self_test(write, read)
        merge_self_test(write, read)
    print("self-test pass")
    return 0


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dry-run", action="store_true", help="print the changes, write nothing")
    parser.add_argument("--self-test", action="store_true", help="run the built-in fixtures and exit")
    parser.add_argument("--split", action="append", default=[], metavar="OLD", help="OLD was split into several NEW pages")
    parser.add_argument("pairs", nargs="*", metavar="OLD[#anchor]=NEW[#anchor]")
    args = parser.parse_args(argv)
    if args.self_test:
        return self_test()
    if not args.pairs:
        parser.error("at least one OLD=NEW pair is required")
    try:
        moves = parse_pairs(args.pairs)
    except ValueError as e:
        parser.error(str(e))
    root = Path(subprocess.run(["git", "rev-parse", "--show-toplevel"], check=True, capture_output=True, text=True).stdout.strip())
    if any(o not in {k[0] for k in moves} for o in args.split):
        parser.error("--split OLD must also appear as an OLD in a pair")
    return run(root, moves, args.dry_run, frozenset(args.split))


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
