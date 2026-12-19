#!/usr/bin/env bash
# C7 (#1736): every package a module's committed ABI dumps name must come from a dependency the module's
# published JVM POM lists at compile scope (directly, or through a compile-scope dev.fediim dependency).
# Example: tools/verify-api-scopes.sh /tmp/m2 1.0.0-SNAPSHOT anysdui-runtime anysdui-compose-foundation
#   verify-api-scopes.sh <repo> <version> <module>...   exit 1 with one FAIL line per defect
#   verify-api-scopes.sh --self-test                    run the fixtures only (verify-publication.sh --self-test-checks)
# <repo> is a maven.repo.local that verify-publication.sh published into; the dumps are read from the checkout
# (API_SCOPES_ROOT overrides the git toplevel). Bash 3.2 safe: no associative arrays.
set -euo pipefail

# Package prefix -> providing artifacts (alternatives separated by |). Longest prefix wins.
# A package under dev.fediim is provided by the module(s) whose dumps declare it, not by this table.
PROVIDERS='androidx.compose.runtime org.jetbrains.compose.runtime:runtime
androidx.compose.ui org.jetbrains.compose.ui:ui
androidx.compose.foundation org.jetbrains.compose.foundation:foundation
androidx.compose.material3 org.jetbrains.compose.material3:material3
kotlinx.coroutines org.jetbrains.kotlinx:kotlinx-coroutines-core
kotlinx.serialization.json org.jetbrains.kotlinx:kotlinx-serialization-json
kotlinx.serialization org.jetbrains.kotlinx:kotlinx-serialization-core|org.jetbrains.kotlinx:kotlinx-serialization-json
io.ktor.client io.ktor:ktor-client-core'
# Per-module exemption: the KSP host supplies these types at processing time (L5).
PROCESSOR_MODULE=anysdui-processor
PROCESSOR_EXEMPT_PACKAGE=com.google.devtools.ksp

ROOT="" REPO="" VERSION="" WORK="" VISITED="" BAD=""

# pom_path <module>: the JVM POM of a module (the processor publishes a plain one).
pom_path() {
  if [[ "$1" == "$PROCESSOR_MODULE" ]]; then
    echo "$REPO/dev/fediim/$1/$VERSION/$1-$VERSION.pom"
  else
    echo "$REPO/dev/fediim/$1-jvm/$VERSION/$1-jvm-$VERSION.pom"
  fi
}

# pom_deps <pom>: one "group|artifact|scope|optional" line per direct dependency, with
# <dependencyManagement> and <exclusions> removed first so neither can pose as a dependency.
pom_deps() {
  awk '
    function without(text, opening, closing,    start, rest, stop) {
      while ((start = index(text, opening)) > 0) {
        rest = substr(text, start)
        stop = index(rest, closing)
        if (stop == 0) break
        text = substr(text, 1, start - 1) substr(rest, stop + length(closing))
      }
      return text
    }
    function tag(p, name,    re) {
      re = "<" name ">[^<]*</" name ">"
      if (match(p, re)) return substr(p, RSTART + length(name) + 2, RLENGTH - 2 * length(name) - 5)
      return ""
    }
    { all = all $0 }
    END {
      all = without(all, "<dependencyManagement>", "</dependencyManagement>")
      all = without(all, "<exclusions>", "</exclusions>")
      n = split(all, parts, "</dependency>")
      for (i = 1; i < n; i++) {
        p = parts[i]
        sub(/.*<dependency>/, "", p)
        print tag(p, "groupId") "|" tag(p, "artifactId") "|" tag(p, "scope") "|" tag(p, "optional")
      }
    }' "$1"
}

# dep_state <pom> <group:artifact>: compile | runtime | provided | test | optional | absent.
# The artifact may carry a -jvm or -desktop suffix; the group must match exactly.
dep_state() {
  local group="${2%%:*}" artifact="${2#*:}"
  pom_deps "$1" | awk -F'|' -v g="$group" -v a="$artifact" '
    $1 == g && ($2 == a || $2 == a "-jvm" || $2 == a "-desktop") {
      if ($4 == "true") print "optional"
      else if ($3 == "") print "compile"
      else print $3
      found = 1
      exit
    }
    END { if (!found) print "absent" }'
}

# provided <module> <alt>...: 0 when one alternative reaches the module's consumers at compile scope.
# A direct listing decides alone (Maven nearest-wins); otherwise compile-scope dev.fediim dependencies are searched.
provided() {
  local module="$1" pom state alt listed=0 sibling kept=""
  shift
  pom="$(pom_path "$module")"
  if [[ ! -f "$pom" ]]; then
    BAD="$* has no POM to read at $pom"
    return 1
  fi
  VISITED="$VISITED $module "
  for alt in "$@"; do
    state="$(dep_state "$pom" "$alt")"
    [[ "$state" == compile ]] && return 0
    if [[ "$state" != absent ]]; then
      listed=1
      BAD="$alt is $state in $pom"
    fi
  done
  ((listed == 0)) || return 1
  while IFS= read -r sibling; do
    [[ -n "$sibling" && "$VISITED" != *" $sibling "* ]] || continue
    provided "$sibling" "$@" && return 0
    [[ "$BAD" == *" is absent in "* || "$BAD" == *"has no POM"* ]] || kept="$BAD"
  done < <(pom_deps "$pom" | awk -F'|' '$1 == "dev.fediim" && ($3 == "" || $3 == "compile") && $4 != "true" { sub(/-jvm$/, "", $2); print $2 }')
  BAD="${kept:-$* is absent in $pom}"
  return 1
}

# dump_files <module>: the module's klib and JVM ABI dumps.
dump_files() {
  find "$ROOT/$1/api" -name '*.api' 2> /dev/null | sort
}

# Every "package type" pair a dump names, one per package: klib writes pkg.sub/Type, the JVM dump pkg/sub/Type.
REF_RE='([a-z][A-Za-z0-9_]*[./])*[a-z][A-Za-z0-9_]*/[A-Z][A-Za-z0-9_]*'
module_refs() {
  local file
  while IFS= read -r file; do grep -oE "$REF_RE" "$file" || true; done < <(dump_files "$1") | awk '
    { n = split($0, a, "/"); pkg = a[1]; for (i = 2; i < n; i++) pkg = pkg "." a[i]
      if (!(pkg in seen)) { seen[pkg] = 1; print pkg, a[n] } }'
}

# Packages a module declares: the klib signature comment names the declaration; a JVM class line names its class.
module_declared() {
  local file
  while IFS= read -r file; do
    case "$file" in
      *.klib.api) awk '{ i = index($0, " // "); if (i) { c = substr($0, i + 4); if (match(c, /^[a-z][A-Za-z0-9_.]*\//)) print substr(c, 1, RLENGTH - 1) } }' "$file" ;;
      *) awk '{ for (i = 1; i < NF; i++) if ($i == "class" || $i == "interface") { n = split($(i + 1), a, "/"); p = a[1]; for (j = 2; j < n; j++) p = p "." a[j]; if (n > 1) print p; break } }' "$file" ;;
    esac
  done < <(dump_files "$1") | sort -u
}

# providers_of <package>: the alternatives that provide it, or nothing.
providers_of() {
  local pkg="$1" best="" best_len=0 prefix alts modules
  modules="$(grep -lxF -- "$pkg" "$WORK"/decl/* 2> /dev/null | while IFS= read -r f; do echo "dev.fediim:$(basename "$f")"; done | paste -sd'|' -)"
  if [[ -n "$modules" ]]; then
    echo "$modules"
    return 0
  fi
  while read -r prefix alts; do
    if [[ ("$pkg" == "$prefix" || "$pkg" == "$prefix."*) && ${#prefix} -gt $best_len ]]; then
      best="$alts"
      best_len=${#prefix}
    fi
  done <<< "$PROVIDERS"
  echo "$best"
}

# check_module <module>: prints a FAIL line per package whose provider does not reach consumers at compile scope.
check_module() {
  local module="$1" pkg sample alts failures=0 alt_list
  while read -r pkg sample; do
    [[ -n "$pkg" ]] || continue
    case "$pkg" in kotlin | kotlin.* | java.*) continue ;; esac
    grep -qxF -- "$pkg" "$WORK/decl/$module" 2> /dev/null && continue
    [[ "$module" == "$PROCESSOR_MODULE" && "$pkg" == "$PROCESSOR_EXEMPT_PACKAGE"* ]] && continue
    alts="$(providers_of "$pkg")"
    if [[ -z "$alts" ]]; then
      echo "FAIL: $module ABI names $pkg ($sample): no provider is mapped for it in verify-api-scopes.sh" >&2
      failures=$((failures + 1))
      continue
    fi
    VISITED="" BAD=""
    IFS='|' read -r -a alt_list <<< "$alts"
    if ! provided "$module" "${alt_list[@]}"; then
      echo "FAIL: $module ABI names $pkg ($sample): $BAD" >&2
      failures=$((failures + 1))
    fi
  done < "$WORK/refs/$module"
  ((failures == 0))
}

# run_checks <module>...: 0 when every module passes.
run_checks() {
  local module status=0
  WORK="$(mktemp -d)"
  mkdir -p "$WORK/decl" "$WORK/refs"
  for module in "$@"; do
    module_declared "$module" > "$WORK/decl/$module"
    module_refs "$module" > "$WORK/refs/$module"
  done
  for module in "$@"; do check_module "$module" || status=1; done
  rm -rf "$WORK"
  return "$status"
}

# ---- self-test fixtures: modules anysdui-a (checked), anysdui-b and anysdui-c (siblings) under a temp ROOT/REPO ----
ST=""
fx_reset() { rm -rf "$ST"; mkdir -p "$ST/repo"; ROOT="$ST/root" REPO="$ST/repo" VERSION=1; }
# fx_dump <module> <klib|jvm> <line>...: dump lines, verbatim.
fx_dump() {
  local module="$1" kind="$2" dir file
  shift 2
  if [[ "$kind" == klib ]]; then dir="$ROOT/$module/api" file="$module.klib.api"; else dir="$ROOT/$module/api/jvm" file="$module.api"; fi
  mkdir -p "$dir"
  printf '%s\n' "$@" >> "$dir/$file"
}
# fx_dep <group:artifact:scope[:opt]>: scope "-" means none; a spec starting with < is raw XML.
fx_dep() {
  local IFS=:
  # shellcheck disable=SC2086
  set -- $1
  local x="<dependency><groupId>$1</groupId><artifactId>$2</artifactId>"
  [[ "$3" == "-" ]] || x="$x<scope>$3</scope>"
  [[ "${4:-}" != opt ]] || x="$x<optional>true</optional>"
  echo "$x</dependency>"
}
# fx_pom <module> <dep>...
fx_pom() {
  local module="$1" pom dep body=""
  shift
  pom="$(pom_path "$module")"
  mkdir -p "$(dirname "$pom")"
  for dep in "$@"; do
    if [[ "$dep" == "<"* ]]; then body="$body$dep"; else body="$body$(fx_dep "$dep")"; fi
  done
  echo "<project><groupId>dev.fediim</groupId><artifactId>$module-jvm</artifactId><dependencies>$body</dependencies></project>" > "$pom"
}

self_test() {
  local failures=0 actual
  ST="$(mktemp -d)"
  trap 'rm -rf "$ST"' EXIT
  # expect <pass|fail> <label> <module>...: runs the check on the current fixture.
  expect() {
    local expected="$1" label="$2"
    shift 2
    actual=pass
    run_checks "$@" 2> /dev/null || actual=fail
    if [[ "$actual" == "$expected" ]]; then echo "OK: $label -> $expected"; else echo "FAIL: $label -> expected $expected, got $actual" >&2; failures=$((failures + 1)); fi
  }
  local RT=org.jetbrains.compose.runtime:runtime UI=org.jetbrains.compose.ui:ui
  local RTREF='public final fun f (Landroidx/compose/runtime/Composer;)V'

  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT:compile"
  expect pass "direct compile scope" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT:-"
  expect pass "direct unscoped" anysdui-a
  for scope in runtime provided test; do
    fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT:$scope"
    expect fail "direct $scope scope" anysdui-a
  done
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT:compile:opt"
  expect fail "optional dependency" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a
  expect fail "absent, no sibling" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a dev.fediim:anysdui-b-jvm:compile; fx_pom anysdui-b "$RT:compile"
  expect pass "absent, sibling provides at compile (recursion)" anysdui-a anysdui-b
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a dev.fediim:anysdui-b-jvm:compile; fx_pom anysdui-b "$RT:runtime"
  expect fail "absent, sibling lists it at runtime" anysdui-a anysdui-b
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT:runtime" dev.fediim:anysdui-b-jvm:compile; fx_pom anysdui-b "$RT:compile"
  expect fail "direct runtime beats a sibling's compile (nearest wins)" anysdui-a anysdui-b
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a dev.fediim:anysdui-b-jvm:runtime; fx_pom anysdui-b "$RT:compile"
  expect fail "sibling listed at runtime is not searched" anysdui-a anysdui-b
  fx_reset; fx_dump anysdui-a jvm "$RTREF"
  fx_pom anysdui-a "<dependencyManagement><dependencies>$(fx_dep "$RT:compile")</dependencies></dependencyManagement>"
  expect fail "only in dependencyManagement" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"
  fx_pom anysdui-a "<dependency><exclusions><exclusion><groupId>org.jetbrains.compose.runtime</groupId><artifactId>runtime</artifactId></exclusion></exclusions><groupId>x</groupId><artifactId>y</artifactId></dependency>"
  expect fail "only inside exclusions" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a other.group:runtime:compile
  expect fail "same artifactId under another group" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a '${rt.group}:runtime:compile'
  expect fail "property groupId" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT-desktop:compile"
  expect pass "-desktop suffix" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT-jvm:compile"
  expect pass "-jvm suffix" anysdui-a
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a "$RT-android:compile"
  expect fail "-android suffix" anysdui-a
  fx_reset; fx_dump anysdui-a jvm 'public final fun f (Lkotlinx/serialization/KSerializer;)V'; fx_pom anysdui-a org.jetbrains.kotlinx:kotlinx-serialization-json:compile
  expect pass "alternate provider from the table" anysdui-a
  fx_reset; fx_dump anysdui-a jvm 'public final fun f (Lcom/unknown/Thing;)V'; fx_pom anysdui-a "$RT:compile"
  expect fail "package matching no rule" anysdui-a
  fx_reset; fx_dump anysdui-a jvm 'public final fun f (Ljava/lang/String;Lkotlin/collections/List;)V'; fx_pom anysdui-a
  expect pass "kotlin.* and java.* skipped" anysdui-a
  fx_reset; fx_dump anysdui-a jvm 'public final class own/pkg/Own {' 'public final fun f (Lown/pkg/Own;)V'; fx_pom anysdui-a
  expect pass "own package skipped" anysdui-a
  fx_reset; fx_dump anysdui-a klib 'final class own.pkg/Own { // own.pkg/Own|null[0]' 'final fun f(own.pkg/Own) // own.pkg/f|f(own.pkg.Own){}[0]'; fx_pom anysdui-a
  expect pass "own package skipped (klib)" anysdui-a
  fx_reset; fx_dump anysdui-a jvm 'public final fun f (Ldev/fediim/split/Thing;)V'
  fx_dump anysdui-b jvm 'public final class dev/fediim/split/Thing {'; fx_dump anysdui-c jvm 'public final class dev/fediim/split/Other {'
  fx_pom anysdui-a dev.fediim:anysdui-c-jvm:compile; fx_pom anysdui-b; fx_pom anysdui-c
  expect pass "package declared by two modules, either satisfies" anysdui-a anysdui-b anysdui-c
  fx_reset; fx_dump anysdui-a jvm 'public final fun f (Lcom/google/devtools/ksp/processing/Resolver;)V'; fx_pom anysdui-a
  expect fail "KSP reference in a non-processor module" anysdui-a
  fx_reset; fx_dump anysdui-processor jvm 'public final fun f (Lcom/google/devtools/ksp/processing/Resolver;)V'; fx_pom anysdui-processor
  expect pass "KSP reference in the processor" anysdui-processor
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a dev.fediim:anysdui-b-jvm:compile; fx_pom anysdui-b dev.fediim:anysdui-a-jvm:compile
  expect fail "recursion cycle terminates (and finds nothing)" anysdui-a anysdui-b
  fx_reset; fx_dump anysdui-a jvm "$RTREF"; fx_pom anysdui-a dev.fediim:anysdui-b-jvm:compile
  fx_pom anysdui-b dev.fediim:anysdui-a-jvm:compile dev.fediim:anysdui-c-jvm:compile; fx_pom anysdui-c "$RT:compile"
  expect pass "recursion cycle terminates, then a later sibling provides" anysdui-a anysdui-b anysdui-c

  ((failures == 0)) || exit 1
  echo "OK: verify-api-scopes self-test"
}

if [[ "${1:-}" == --self-test ]]; then
  self_test
  exit 0
fi
[[ $# -ge 3 ]] || { echo "usage: $0 <repo> <version> <module>... | --self-test" >&2; exit 2; }
REPO="$1" VERSION="$2"
shift 2
ROOT="${API_SCOPES_ROOT:-$(git rev-parse --show-toplevel)}"
run_checks "$@" || exit 1
echo "OK: the ABI of $# modules names only types whose provider reaches consumers at compile scope"
