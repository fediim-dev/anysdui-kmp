#!/usr/bin/env bash
# Verify that the AnySDUI libraries publish correctly and safely for Maven Central and GitHub Packages (#195, #196, #1671).
# Example: tools/verify-publication.sh            (modes listed below)
#
# Default mode publishes every module into a temporary maven.repo.local (never ~/.m2), checks the
# module set (the libraries plus anysdui-bom), per-target publications, sources/javadoc jars (not for the pom-only BOM),
# that the BOM constrains exactly the libraries at VERSION_NAME, POM fields and that every package the ABI dumps name
# comes from a compile-scope dependency (verify-api-scopes.sh, C7) and that anysdui-validation lists no
# Compose and no Ktor dependency (RFC-0009), then compiles contract/publishing-smoke (and its catalogOnly
# compilation, which sees only a catalog) against that repository and requires that optInNegative fails.
# It then compiles the debug variant of contract/android-smoke (#1284), an Android-only wrapper module over a
# design system module, and checks the renamed component and the generated paths.
#   --signed              republish a non-SNAPSHOT version with a throwaway GPG key; every artifact needs an .asc
#   --unsigned-release    republish a non-SNAPSHOT version with no key; must succeed and produce no .asc
#   --guard-only          only run the Maven Central publish task scope guard
#   --remote <version>    compile contract/publishing-smoke against GitHub Packages only; needs
#                         ORG_GRADLE_PROJECT_GitHubPackagesUsername/Password (a token with read:packages)
#   --check-snapshot      exit 1 unless VERSION_NAME ends in -SNAPSHOT (publish-snapshot.yml)
#   --check-release <tag> exit 1 unless <tag> is v$VERSION_NAME and VERSION_NAME is not a SNAPSHOT (publish-release.yml)
#   --self-test-checks    run the version, POM, BOM, ABI dump, and Central guard checks against fixtures
# Uses bash, git, find, grep, gpg (only for --signed) and the repository's Gradle wrapper.
set -euo pipefail

MODE="${1:-default}"
MODE_ARG="${2:-}"
USAGE="usage: $0 [--signed | --unsigned-release | --guard-only | --check-abi-dumps | --remote <version> | --check-snapshot | --check-release <tag> | --self-test-checks]"
case "$MODE" in
  default | --signed | --unsigned-release | --guard-only | --check-abi-dumps | --check-snapshot | --self-test-checks) ;;
  --remote | --check-release)
    [[ -n "$MODE_ARG" ]] || { echo "$USAGE" >&2; exit 2; }
    ;;
  *)
    echo "$USAGE" >&2
    exit 2
    ;;
esac

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

EXPECTED_MODULES=(
  anysdui-a2a
  anysdui-agent
  anysdui-annotations
  anysdui-compose-3d
  anysdui-compose-basic
  anysdui-compose-charts
  anysdui-compose-cupertino
  anysdui-compose-foundation
  anysdui-compose-markdown
  anysdui-compose-material
  anysdui-compose-material3
  anysdui-compose-mcp
  anysdui-compose-media
  anysdui-compose-testing
  anysdui-compose-xr
  anysdui-processor
  anysdui-protocol
  anysdui-runtime
  anysdui-transport-ktor
  anysdui-validation
)
# The bill of materials (I2): published beside the libraries, constraining exactly EXPECTED_MODULES.
BOM_MODULE=anysdui-bom
# Every Compose group, as the pattern check_no_dependency_group and check_no_module_group match a group with.
COMPOSE_GROUPS='(org[.]jetbrains[.]compose|androidx[.]compose)([.][A-Za-z0-9_.-]*)?'
KMP_SUFFIXES=(android jvm js wasm-js iosarm64 iossimulatorarm64)
# anysdui-runtime and each of its target publications, as an artifact pattern for the two artifact checks.
RUNTIME_ARTIFACTS="anysdui-runtime(-($(IFS='|'; echo "${KMP_SUFFIXES[*]}")))?"
CENTRAL_TASKS='publishToMavenCentral|publishAndReleaseToMavenCentral|publishAllPublicationsToMavenCentralRepository'
CENTRAL_FORBIDDEN_IN_ALLOWLIST='publishToMavenCentral|publishAllPublicationsToMavenCentralRepository'
VERIFY_VERSION="0.0.0-verify"

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

# True when an on: block (whole-line comments and blank lines removed) declares workflow_dispatch and nothing else:
# `on: workflow_dispatch`, `on: [workflow_dispatch]`, or a block `on:` whose only key is `workflow_dispatch:`.
# Anything it cannot read as that shape (flow maps, anchors, tags, quotes, backslashes, tabs, other keys) is rejected.
dispatch_only_on_block() {
  local block="$1"
  if [[ "$(echo "$block" | wc -l)" -eq 1 ]]; then
    echo "$block" | grep -qxE 'on:[[:space:]]*(workflow_dispatch|\[[[:space:]]*workflow_dispatch[[:space:]]*\])[[:space:]]*'
    return
  fi
  echo "$block" | awk '
    NR == 1 { if ($0 !~ /^on:[[:space:]]*$/) exit 1; next }
    /[][{}&*!?\t"\047\\]|<</ { exit 1 }
    { match($0, /^ */); ind = RLENGTH }
    NR == 2 { key = ind; if (key == 0) exit 1 }
    ind <= key { if (ind != key || $0 !~ /^ +workflow_dispatch:[[:space:]]*$/ || ++keys > 1) exit 1 }
    END { if (NR < 2 || keys != 1) exit 1 }
  '
}

# True when a block on: declares push, filtered only by tags: v* (flow `['v*']` or a block list of v* items), optionally beside
# workflow_dispatch:, and no other key. Tag text anywhere else (inputs, descriptions) does not count; any other shape fails.
push_tags_only_on_block() {
  echo "$1" | awk -v q="'" '
    BEGIN {
      v = "(v\\*|" q "v\\*" q "|\"v\\*\")"; c = "[[:space:]]*([[:space:]]#.*)?$"
      flow = "^ +tags:[[:space:]]*\\[[[:space:]]*" v "[[:space:]]*\\]" c; item = "^ +-[[:space:]]*" v c
    }
    NR == 1 { if ($0 !~ /^on:[[:space:]]*$/) exit 1; next }
    /\t/ { exit 1 }
    { match($0, /^ */); ind = RLENGTH }
    NR == 2 { key = ind; if (key == 0) exit 1 }
    ind < key { exit 1 }
    ind == key {
      if ($0 ~ /^ +push:[[:space:]]*$/ && !push++) { sect = "push"; next }
      if ($0 ~ /^ +workflow_dispatch:[[:space:]]*$/ && !wd++) { sect = "wd"; next }
      exit 1
    }
    sect == "wd" { if ($0 ~ /[][{}&*!?"\047\\]|<</) exit 1; next }
    !cind { cind = ind }
    ind == cind {
      if (child++) exit 1
      if ($0 ~ flow) { tags = 1; next }
      if ($0 ~ /^ +tags:[[:space:]]*$/) { list = 1; next }
      exit 1
    }
    ind < cind || !list || $0 !~ item { exit 1 }
    { tags = 1 }
    END { if (!push || !tags) exit 1 }
  '
}

# Only the release workflow (.github/workflows/publish-release.yml, a v* tag push or workflow_dispatch only) and its guide
# (docs/guides/release/publishing.md) may invoke publishAndReleaseToMavenCentral (#1671).
# The DSL call publishToMavenCentral() in *.gradle.kts is configuration; other workflows,
# scripts, Makefile, bare publishToMavenCentral tasks, and Gradle task wiring stay blocked.
check_no_central_invocation() {
  local root="${1:-$REPO_ROOT}"
  local self="tools/verify-publication.sh"
  local release_wf=".github/workflows/publish-release.yml"
  local publish_guide="docs/guides/release/publishing.md"
  local all_files scan_files gradle_files rel full match hits="" wiring="" stripped code on_block

  if [[ -d "$root/.git" ]]; then
    all_files="$(git -C "$root" ls-files --cached --others --exclude-standard)"
    gradle_files="$(git -C "$root" ls-files --cached --others --exclude-standard -- '*.gradle.kts')"
  else
    all_files="$(cd "$root" && find . -type f | sed 's|^\./||' | sort)"
    gradle_files="$(echo "$all_files" | grep -E '\.gradle\.kts$' || true)"
  fi

  scan_files="$(echo "$all_files" \
    | grep -E '^(\.github/|\tools/|contract/|docs/)|^(README\.md|CONSTRAINTS\.md|Makefile)$|^Dockerfile\.|^docker-compose\.|\.sh$' \
    | grep -vxF "$self" || true)"

  if [[ -n "$scan_files" ]]; then
    while IFS= read -r rel; do
      full="$root/$rel"
      [[ -f "$full" ]] || continue
      if [[ "$rel" == "$release_wf" ]]; then
        match="$(grep -nHE "(gradlew|gradle)[^#]*($CENTRAL_FORBIDDEN_IN_ALLOWLIST)([^[:alnum:]_]|$)" "$full" | sed "s|^|$rel:|" || true)"
        [[ -z "$match" ]] || hits+="$match"$'\n'
        if grep -qE "(gradlew|gradle)[^#]*publishAndReleaseToMavenCentral" "$full"; then
          stripped="$(sed -E 's/#.*$//' "$full")"
          # The trigger checks below read YAML by line and indentation. That holds only when every byte is printable
          # ASCII (no CR, tab or Unicode line break that YAML treats as a line end), the top-level mapping starts in
          # column 0 (so an indented root cannot hide its real on: behind column-0 lines inside a scalar), and every
          # column-0 line is a plain documented workflow key (no quoted, flow, anchored or `?` key, no `true:`-style
          # alias of on, and no scalar continuing in column 0).
          if LC_ALL=C grep -q '[^ -~]' "$full"; then
            echo "FAIL: $rel invokes Maven Central publish but contains a byte outside printable ASCII" >&2
            return 1
          fi
          code="$(sed -E '/^[[:space:]]*#/d; /^[[:space:]]*$/d' "$full")"
          if [[ "$code" == [[:space:]]* ]]; then
            echo "FAIL: $rel invokes Maven Central publish but its top-level mapping does not start in column 0" >&2
            return 1
          fi
          if echo "$code" | grep -vqE '^([[:space:]]|(name|run-name|on|permissions|env|defaults|concurrency|jobs):([[:space:]]|$))'; then
            echo "FAIL: $rel invokes Maven Central publish but has a column-0 line that is not a plain workflow key" >&2
            return 1
          fi
          # The on: block keeps trailing # text, so a '#' inside a string cannot hide a trigger from the checks below.
          on_block="$(echo "$code" | awk '/^on:/ {f = 1; print; next} f && /^[^[:space:]]/ {f = 0} f')"
          if echo "$stripped" | grep -qE '^[[:space:]]*(pull_request[[:alnum:]_]*|branches|branches-ignore)[[:space:]]*:'; then
            echo "FAIL: $rel invokes Maven Central publish with disallowed pull_request or branch triggers" >&2
            return 1
          fi
          if ! dispatch_only_on_block "$on_block" && ! push_tags_only_on_block "$on_block"; then
            echo "FAIL: $rel invokes Maven Central publish without a workflow_dispatch-only or tags: ['v*'] push trigger" >&2
            return 1
          fi
          if ! echo "$stripped" | grep -q -- '--check-release'; then
            echo "FAIL: $rel invokes Maven Central publish without --check-release" >&2
            return 1
          fi
        fi
      elif [[ "$rel" == "$publish_guide" ]]; then
        match="$(grep -nHE "(gradlew|gradle)[^#]*($CENTRAL_FORBIDDEN_IN_ALLOWLIST)([^[:alnum:]_]|$)" "$full" | sed "s|^|$rel:|" || true)"
        [[ -z "$match" ]] || hits+="$match"$'\n'
      else
        match="$(grep -nHE "(gradlew|gradle)[^#]*($CENTRAL_TASKS)" "$full" | sed "s|^|$rel:|" || true)"
        [[ -z "$match" ]] || hits+="$match"$'\n'
      fi
    done <<< "$scan_files"
    if [[ -n "$hits" ]]; then
      echo "FAIL: a disallowed Maven Central publish task is invoked:"$'\n'"${hits%$'\n'}" >&2
      return 1
    fi
  fi

  if [[ -n "$gradle_files" ]]; then
    while IFS= read -r rel; do
      full="$root/$rel"
      [[ -f "$full" ]] || continue
      match="$(grep -nHE '(dependsOn|finalizedBy|mustRunAfter)\(.*MavenCentral' "$full" | sed "s|^|$rel:|" || true)"
      [[ -z "$match" ]] || wiring+="$match"$'\n'
    done <<< "$gradle_files"
    if [[ -n "$wiring" ]]; then
      echo "FAIL: a task is wired to a Maven Central publish task:"$'\n'"${wiring%$'\n'}" >&2
      return 1
    fi
  fi
}

guard_no_central_invocation() {
  check_no_central_invocation "$REPO_ROOT" || exit 1
  echo "OK: Maven Central publishing is limited to release workflow and guide"
}

# Pure version checks shared by the CI workflows; they print nothing on success and return 1 on failure.
check_snapshot_version() {
  local version="$1"
  if [[ "$version" != *-SNAPSHOT ]]; then
    echo "FAIL: snapshot publishing requires a -SNAPSHOT VERSION_NAME, got '$version'" >&2
    return 1
  fi
}

check_release_version() {
  local tag="$1" version="$2"
  if [[ "$version" == *-SNAPSHOT ]]; then
    echo "FAIL: release publishing requires a non-SNAPSHOT VERSION_NAME, got '$version'" >&2
    return 1
  fi
  if [[ "$tag" != "v$version" ]]; then
    echo "FAIL: release tag '$tag' does not match VERSION_NAME '$version' (expected 'v$version')" >&2
    return 1
  fi
}

# Returns 1 unless <pom> has a dependency on <artifact> (or its -jvm variant) at <scope>; a dependency
# without a <scope> element is at compile scope, Maven's default. <dependencyManagement> and <exclusions>
# blocks are not dependencies and are ignored. <artifact> is a literal name without regex characters.
# Prints nothing on success.
check_dependency_scope() {
  local pom="$1" artifact="$2" scope="$3" found
  found="$(awk -v artifact="$artifact" '
    function without(text, opening, closing,    start, rest, stop) {
      while ((start = index(text, opening)) > 0) {
        rest = substr(text, start)
        stop = index(rest, closing)
        if (stop == 0) break
        text = substr(text, 1, start - 1) substr(rest, stop + length(closing))
      }
      return text
    }
    { all = all $0 }
    END {
      all = without(all, "<dependencyManagement>", "</dependencyManagement>")
      all = without(all, "<exclusions>", "</exclusions>")
      n = split(all, parts, "</dependency>")
      for (i = 1; i <= n; i++) if (parts[i] ~ ("<artifactId>" artifact "(-jvm)?</artifactId>")) {
        if (match(parts[i], /<scope>[^<]*<\/scope>/)) print substr(parts[i], RSTART + 7, RLENGTH - 15)
        else print "compile"
        exit
      }
    }' "$pom")"
  if [[ -z "$found" ]]; then
    echo "FAIL: $(basename "$pom") has no dependency on $artifact" >&2
    return 1
  fi
  if [[ "$found" != "$scope" ]]; then
    echo "FAIL: $(basename "$pom") lists $artifact at scope '$found', expected '$scope'" >&2
    return 1
  fi
}

# Returns 1 when <pom> lists a dependency whose groupId matches <group> (an extended regular expression for the
# whole group), at any scope, and when <pom> does not exist.
# <dependencyManagement> and <exclusions> blocks are not dependencies and are ignored. Prints nothing on success.
# An optional third argument names another element of a dependency to match instead (artifactId).
check_no_dependency_group() {
  local pom="$1" group="$2" element="${3:-groupId}" found
  if [[ ! -f "$pom" ]]; then
    echo "FAIL: $pom does not exist" >&2
    return 1
  fi
  found="$(awk -v group="$group" -v element="$element" '
    function without(text, opening, closing,    start, rest, stop) {
      while ((start = index(text, opening)) > 0) {
        rest = substr(text, start)
        stop = index(rest, closing)
        if (stop == 0) break
        text = substr(text, 1, start - 1) substr(rest, stop + length(closing))
      }
      return text
    }
    { all = all $0 }
    END {
      all = without(all, "<dependencyManagement>", "</dependencyManagement>")
      all = without(all, "<exclusions>", "</exclusions>")
      n = split(all, parts, "</dependency>")
      for (i = 1; i <= n; i++) if (parts[i] ~ ("<" element ">[ \t]*" group "[ \t]*</" element ">")) {
        print "found"
        exit
      }
    }' "$pom")"
  if [[ -n "$found" ]]; then
    echo "FAIL: $(basename "$pom") lists a dependency whose $element matches $group" >&2
    return 1
  fi
}

# Returns 1 when the Gradle module metadata <file> names a dependency whose group matches <group> (as above),
# and when it does not exist.
# Gradle consumers resolve from this file in preference to the POM. An optional third argument names another
# key of a dependency to match instead (module).
check_no_module_group() {
  local file="$1" group="$2" key="${3:-group}"
  if [[ ! -f "$file" ]]; then
    echo "FAIL: $file does not exist" >&2
    return 1
  fi
  if grep -Eq "\"$key\"[[:space:]]*:[[:space:]]*\"$group\"" "$file"; then
    echo "FAIL: $(basename "$file") lists a dependency whose $key matches $group" >&2
    return 1
  fi
}

# The same two checks for an artifact instead of a group: <pattern> matches a whole artifactId (POM) or
# module name (Gradle module metadata).
check_no_dependency_artifact() { check_no_dependency_group "$1" "$2" artifactId; }
check_no_module_artifact() { check_no_module_group "$1" "$2" module; }

# The set comparison both BOM checks share, as awk functions: <found> and <wanted> are sets of
# "group:artifact:version" keys; every difference is printed as one line headed by <label>.
BOM_AWK_FUNCTIONS='
function value(text, name,    found) {
  if (!match(text, "<" name ">[^<]*</" name ">")) return ""
  found = substr(text, RSTART + length(name) + 2, RLENGTH - 2 * length(name) - 5)
  gsub(/^[ \t]+|[ \t]+$/, "", found)
  return found
}
function jvalue(text, key,    found) {
  if (!match(text, "\"" key "\":\"[^\"]*\"")) return ""
  return substr(text, RSTART + length(key) + 4, RLENGTH - length(key) - 5)
}
function load(list,    parts, count, i) {
  count = split(list, parts, " ")
  for (i = 1; i <= count; i++) wanted[parts[i]] = 1
}
function compare(label, found,    key) {
  for (key in wanted) if (!(key in found)) print label " is missing " key
  for (key in found) {
    if (!(key in wanted)) print label " has unexpected " key
    else if (found[key] > 1) print label " lists " key " more than once"
  }
}'

# Returns 1, printing which artifact is missing, unexpected or at another version, unless the BOM's <pom> and
# Gradle module metadata <module-file> constrain exactly the dev.fediim <artifact>... at <version> and nothing
# else (I1). The POM may hold no <dependencies> outside <dependencyManagement>; the module metadata may hold
# no dependencies in any variant. Both files must exist. Prints nothing on success.
check_bom_constraints() {
  local pom="$1" module_file="$2" version="$3" artifact wanted='' problems
  shift 3
  for artifact in "$@"; do wanted="$wanted dev.fediim:$artifact:$version"; done
  local file
  for file in "$pom" "$module_file"; do
    if [[ ! -f "$file" ]]; then
      echo "FAIL: $file does not exist" >&2
      return 1
    fi
  done
  problems="$(awk -v wanted_list="$wanted" "$BOM_AWK_FUNCTIONS"'
    { all = all $0 }
    END {
      load(wanted_list)
      start = index(all, "<dependencyManagement>")
      stop = index(all, "</dependencyManagement>")
      if (!start || !stop) { print "<dependencyManagement> is missing"; exit }
      rest = substr(all, 1, start - 1) substr(all, stop + length("</dependencyManagement>"))
      if (index(rest, "<dependency>")) print "<dependencies> outside <dependencyManagement>"
      count = split(substr(all, start, stop - start), parts, "</dependency>")
      for (i = 1; i < count; i++) found[value(parts[i], "groupId") ":" value(parts[i], "artifactId") ":" value(parts[i], "version")]++
      compare("<dependencyManagement>", found)
    }' "$pom")"
  if [[ -n "$problems" ]]; then
    echo "FAIL: $(basename "$pom"):"$'\n'"$problems" >&2
    return 1
  fi
  problems="$(awk -v wanted_list="$wanted" "$BOM_AWK_FUNCTIONS"'
    { all = all $0 }
    END {
      gsub(/[ \t]/, "", all)
      load(wanted_list)
      separator = "{\"name\":\""
      variants_count = 0
      rest = all
      while ((at = index(rest, separator)) > 0) {
        rest = substr(rest, at + length(separator))
        next_at = index(rest, separator)
        variants[++variants_count] = (next_at > 0) ? substr(rest, 1, next_at - 1) : rest
      }
      if (variants_count == 0) { print "no variants"; exit }
      for (i = 1; i <= variants_count; i++) {
        text = variants[i]
        label = "variant " substr(text, 1, index(text, "\"") - 1)
        if (index(text, "\"dependencies\":[")) print label " lists dependencies"
        split("", found)
        start = index(text, "\"dependencyConstraints\":[")
        if (start) {
          list = substr(text, start + length("\"dependencyConstraints\":["))
          list = substr(list, 1, index(list, "]") - 1)
          # Every entry must have the shape parsed below; one of another shape would otherwise go uncounted.
          groups = list
          entries = gsub(/"group":/, "", groups)
          parsed = 0
          while (match(list, /\{"group":"[^"]*","module":"[^"]*","version":\{"requires":"[^"]*"\}\}/)) {
            entry = substr(list, RSTART, RLENGTH)
            found[jvalue(entry, "group") ":" jvalue(entry, "module") ":" jvalue(entry, "requires")]++
            parsed++
            list = substr(list, RSTART + RLENGTH)
          }
          if (parsed != entries) print label " has a constraint of another shape"
        }
        compare(label, found)
      }
    }' "$module_file")"
  if [[ -n "$problems" ]]; then
    echo "FAIL: $(basename "$module_file"):"$'\n'"$problems" >&2
    return 1
  fi
}

# Returns 1, printing the reason, unless <version-dir> holds anysdui-bom-<version>.pom with
# <packaging>pom</packaging> and no *.jar file of any kind (I4: Central needs no sources or javadoc jar for a
# pom-packaged artifact). Prints nothing on success.
check_bom_packaging() {
  local dir="$1" version="$2" pom jars
  pom="$dir/$BOM_MODULE-$version.pom"
  if [[ ! -f "$pom" ]]; then
    echo "FAIL: $pom does not exist" >&2
    return 1
  fi
  if ! grep -q '<packaging>pom</packaging>' "$pom"; then
    echo "FAIL: $(basename "$pom") is not pom-packaged" >&2
    return 1
  fi
  jars="$(find "$dir" -name '*.jar')"
  if [[ -n "$jars" ]]; then
    echo "FAIL: the BOM publishes a jar:"$'\n'"$jars" >&2
    return 1
  fi
}

self_test_checks() {
  local failures=0
  expect() {
    local expected="$1" label="$2"
    shift 2
    local actual=pass
    "$@" 2> /dev/null || actual=fail
    if [[ "$actual" == "$expected" ]]; then
      echo "OK: $label -> $expected"
    else
      echo "FAIL: $label -> expected $expected, got $actual" >&2
      failures=$((failures + 1))
    fi
  }
  expect pass "snapshot check accepts 0.1.0-SNAPSHOT" check_snapshot_version "0.1.0-SNAPSHOT"
  expect fail "snapshot check rejects 0.1.0" check_snapshot_version "0.1.0"
  expect pass "release check accepts tag v0.1.0 for 0.1.0" check_release_version "v0.1.0" "0.1.0"
  expect fail "release check rejects tag v0.2.0 for 0.1.0" check_release_version "v0.2.0" "0.1.0"
  expect fail "release check rejects SNAPSHOT tag v0.1.0-SNAPSHOT" check_release_version "v0.1.0-SNAPSHOT" "0.1.0-SNAPSHOT"
  expect fail "release check rejects tag 0.1.0 without v" check_release_version "0.1.0" "0.1.0"
  local fixtures stdlib json_runtime
  fixtures="$(mktemp -d)"
  # This mode exits before the publish modes install their own EXIT trap.
  trap "rm -rf '$fixtures'" EXIT
  stdlib='<dependency><groupId>org.jetbrains.kotlin</groupId><artifactId>kotlin-stdlib</artifactId><scope>compile</scope></dependency>'
  json_runtime='<dependency><artifactId>kotlinx-serialization-json-jvm</artifactId><scope>runtime</scope></dependency>'
  # pom_fixture <name> <dependencies after kotlin-stdlib> [<elements before the dependencies block>]
  pom_fixture() {
    printf '<project><artifactId>fixture-jvm</artifactId>%s<dependencies>%s%s</dependencies></project>\n' "${3:-}" "$stdlib" "$2" > "$fixtures/$1.pom"
  }
  pom_fixture compile '<dependency><artifactId>kotlinx-serialization-json-jvm</artifactId><scope>compile</scope></dependency>'
  pom_fixture unscoped '<dependency><artifactId>kotlinx-serialization-json-jvm</artifactId></dependency>'
  pom_fixture runtime "$json_runtime"
  pom_fixture absent ''
  pom_fixture managed "$json_runtime" '<dependencyManagement><dependencies><dependency><artifactId>kotlinx-serialization-json-jvm</artifactId></dependency></dependencies></dependencyManagement>'
  pom_fixture excluded "<dependency><artifactId>other</artifactId><scope>compile</scope><exclusions><exclusion><artifactId>kotlinx-serialization-json-jvm</artifactId></exclusion></exclusions></dependency>$json_runtime"
  pom_fixture sibling "<dependency><artifactId>kotlinx-serialization-json-okio-jvm</artifactId><scope>compile</scope></dependency>$json_runtime"
  expect pass "scope check accepts compile scope" check_dependency_scope "$fixtures/compile.pom" kotlinx-serialization-json compile
  expect pass "scope check accepts a dependency without a scope element" check_dependency_scope "$fixtures/unscoped.pom" kotlinx-serialization-json compile
  expect fail "scope check rejects runtime scope beside a compile-scoped dependency" check_dependency_scope "$fixtures/runtime.pom" kotlinx-serialization-json compile
  expect fail "scope check rejects a POM without the dependency" check_dependency_scope "$fixtures/absent.pom" kotlinx-serialization-json compile
  expect fail "scope check ignores an unscoped dependencyManagement entry" check_dependency_scope "$fixtures/managed.pom" kotlinx-serialization-json compile
  expect fail "scope check ignores an exclusion naming the artifact" check_dependency_scope "$fixtures/excluded.pom" kotlinx-serialization-json compile
  expect fail "scope check ignores a sibling artifact with the same prefix" check_dependency_scope "$fixtures/sibling.pom" kotlinx-serialization-json compile
  local ktor='<dependency><groupId>io.ktor</groupId><artifactId>ktor-client-core-jvm</artifactId><scope>runtime</scope></dependency>'
  pom_fixture ktor "$ktor"
  pom_fixture ktor_managed '' "<dependencyManagement><dependencies>$ktor</dependencies></dependencyManagement>"
  pom_fixture ktor_excluded '<dependency><groupId>other</groupId><artifactId>other</artifactId><exclusions><exclusion><groupId>io.ktor</groupId><artifactId>ktor-client-core-jvm</artifactId></exclusion></exclusions></dependency>'
  expect fail "group check rejects a runtime-scoped io.ktor dependency" check_no_dependency_group "$fixtures/ktor.pom" io.ktor
  expect pass "group check accepts a POM without the group" check_no_dependency_group "$fixtures/absent.pom" io.ktor
  expect pass "group check ignores a dependencyManagement entry" check_no_dependency_group "$fixtures/ktor_managed.pom" io.ktor
  expect pass "group check ignores an exclusion naming the group" check_no_dependency_group "$fixtures/ktor_excluded.pom" io.ktor
  pom_fixture ktor_bare '<dependency><groupId> io.ktor </groupId></dependency>'
  expect fail "group check rejects a match without an artifactId and with inner whitespace" check_no_dependency_group "$fixtures/ktor_bare.pom" io.ktor
  expect fail "group check rejects a POM that does not exist" check_no_dependency_group "$fixtures/missing.pom" io.ktor
  printf '{"variants":[{"dependencies":[{"group": "io.ktor","module":"ktor-client-core"}]}]}\n' > "$fixtures/ktor.module"
  printf '{"variants":[{"dependencies":[{"group":"org.jetbrains.kotlin","module":"kotlin-stdlib"}]}]}\n' > "$fixtures/clean.module"
  expect fail "module metadata check rejects an io.ktor dependency" check_no_module_group "$fixtures/ktor.module" io.ktor
  expect pass "module metadata check accepts a file without the group" check_no_module_group "$fixtures/clean.module" io.ktor
  expect fail "module metadata check rejects a file that does not exist" check_no_module_group "$fixtures/missing.module" io.ktor
  pom_fixture compose_jb '<dependency><groupId>org.jetbrains.compose.runtime</groupId><artifactId>runtime</artifactId><scope>runtime</scope></dependency>'
  pom_fixture compose_androidx '<dependency><groupId>androidx.compose.ui</groupId><artifactId>ui</artifactId></dependency>'
  pom_fixture compose_exact '<dependency><groupId>org.jetbrains.compose</groupId><artifactId>compose-gradle-plugin</artifactId></dependency>'
  pom_fixture compose_lookalike '<dependency><groupId>androidx.composables</groupId><artifactId>other</artifactId></dependency><dependency><groupId>org.jetbrains.composeX</groupId><artifactId>other</artifactId></dependency>'
  expect fail "group check rejects a JetBrains Compose group" check_no_dependency_group "$fixtures/compose_jb.pom" "$COMPOSE_GROUPS"
  expect fail "group check rejects an androidx Compose group" check_no_dependency_group "$fixtures/compose_androidx.pom" "$COMPOSE_GROUPS"
  expect fail "group check rejects the bare Compose group" check_no_dependency_group "$fixtures/compose_exact.pom" "$COMPOSE_GROUPS"
  expect pass "group check accepts groups that only start like a Compose group" check_no_dependency_group "$fixtures/compose_lookalike.pom" "$COMPOSE_GROUPS"
  printf '{"variants":[{"dependencies":[{"group":"org.jetbrains.compose.foundation","module":"foundation"}]}]}\n' > "$fixtures/compose.module"
  expect fail "module metadata check rejects a Compose group" check_no_module_group "$fixtures/compose.module" "$COMPOSE_GROUPS"
  expect pass "module metadata check accepts a file without a Compose group" check_no_module_group "$fixtures/clean.module" "$COMPOSE_GROUPS"
  printf '{"variants":[{"dependencies":[{"group":"androidx.composables","module":"other"}]}]}\n' > "$fixtures/lookalike.module"
  expect pass "module metadata check accepts a group that only starts like a Compose group" check_no_module_group "$fixtures/lookalike.module" "$COMPOSE_GROUPS"
  local name
  for name in anysdui-runtime anysdui-runtime-jvm anysdui-runtime-iosarm64; do
    pom_fixture "artifact_$name" "<dependency><groupId>dev.fediim</groupId><artifactId>$name</artifactId><scope>runtime</scope></dependency>"
    expect fail "artifact check rejects a runtime-scoped $name" check_no_dependency_artifact "$fixtures/artifact_$name.pom" "$RUNTIME_ARTIFACTS"
    printf '{"variants":[{"dependencies":[{"group":"dev.fediim","module":"%s"}]}]}\n' "$name" > "$fixtures/artifact_$name.module"
    expect fail "module metadata artifact check rejects $name" check_no_module_artifact "$fixtures/artifact_$name.module" "$RUNTIME_ARTIFACTS"
  done
  pom_fixture artifact_clean '<dependency><groupId>dev.fediim</groupId><artifactId>anysdui-validation-jvm</artifactId></dependency><dependency><groupId>dev.fediim</groupId><artifactId>anysdui-runtime-extras</artifactId></dependency>'
  pom_fixture artifact_excluded '<dependency><groupId>other</groupId><artifactId>other</artifactId><exclusions><exclusion><groupId>dev.fediim</groupId><artifactId>anysdui-runtime</artifactId></exclusion></exclusions></dependency>'
  expect pass "artifact check accepts anysdui-validation and a look-alike" check_no_dependency_artifact "$fixtures/artifact_clean.pom" "$RUNTIME_ARTIFACTS"
  expect pass "artifact check ignores an exclusion naming the artifact" check_no_dependency_artifact "$fixtures/artifact_excluded.pom" "$RUNTIME_ARTIFACTS"
  printf '{"variants":[{"dependencies":[{"group":"dev.fediim","module":"anysdui-validation"},{"group":"dev.fediim","module":"anysdui-runtime-extras"}]}]}\n' > "$fixtures/artifact_clean.module"
  expect pass "module metadata artifact check accepts anysdui-validation and a look-alike" check_no_module_artifact "$fixtures/artifact_clean.module" "$RUNTIME_ARTIFACTS"
  # The BOM checks (I1, I4). bom_case writes a POM and a .module fixture; an argument left out is the full
  # set at $bom_version, one given empty is empty.
  local bom_version=1.2.3 all=("${EXPECTED_MODULES[@]}") full_entries full_constraints
  bom_entries() {
    local version="$1" artifact
    shift
    for artifact in "$@"; do
      printf '<dependency><groupId>dev.fediim</groupId><artifactId>%s</artifactId><version>%s</version></dependency>' "$artifact" "$version"
    done
  }
  bom_constraints() {
    local version="$1" artifact separator=''
    shift
    for artifact in "$@"; do
      printf '%s{"group":"dev.fediim","module":"%s","version":{"requires":"%s"}}' "$separator" "$artifact" "$version"
      separator=,
    done
  }
  bom_without() {
    local artifact
    for artifact in "${all[@]}"; do [[ "$artifact" == "$1" ]] || echo "$artifact"; done
  }
  full_entries="$(bom_entries "$bom_version" "${all[@]}")"
  full_constraints="$(bom_constraints "$bom_version" "${all[@]}")"
  # bom_case <name> [<POM entries> [<variant 1 constraints> [<variant 2 constraints> [<variant 1 extra keys>]]]]
  bom_case() {
    printf '<project><artifactId>anysdui-bom</artifactId><packaging>pom</packaging><dependencyManagement><dependencies>%s</dependencies></dependencyManagement></project>\n' "${2-$full_entries}" > "$fixtures/$1.pom"
    printf '{"formatVersion":"1.1","variants":[{"name":"apiElements","dependencyConstraints":[%s]%s},{"name":"runtimeElements","dependencyConstraints":[%s]}]}\n' "${3-$full_constraints}" "${5:-}" "${4-$full_constraints}" > "$fixtures/$1.module"
  }
  bom_check() { check_bom_constraints "$fixtures/$1.pom" "$fixtures/$1.module" "$bom_version" "${all[@]}"; }
  local other_entry='<dependency><groupId>dev.fediim</groupId><artifactId>anysdui-agent-a2a</artifactId><version>1.2.3</version></dependency>'
  local third_entry='<dependency><groupId>org.jetbrains.kotlin</groupId><artifactId>kotlin-stdlib</artifactId><version>1.2.3</version></dependency>'
  local other_constraint='{"group":"dev.fediim","module":"anysdui-agent-a2a","version":{"requires":"1.2.3"}}'
  local third_constraint='{"group":"org.jetbrains.kotlin","module":"kotlin-stdlib","version":{"requires":"1.2.3"}}'
  bom_case full
  expect pass "BOM check accepts exactly the 20 libraries at the version" bom_check full
  bom_case missing_xr "$(bom_entries "$bom_version" $(bom_without anysdui-compose-xr))"
  expect fail "BOM check rejects a POM without anysdui-compose-xr" bom_check missing_xr
  bom_case extra_fediim "$full_entries$other_entry"
  expect fail "BOM check rejects a POM with a non-C7 dev.fediim entry" bom_check extra_fediim
  bom_case extra_third "$full_entries$third_entry"
  expect fail "BOM check rejects a POM with a third-party entry" bom_check extra_third
  bom_case pom_version "$(bom_entries "$bom_version" $(bom_without anysdui-compose-xr))$(bom_entries 9.9.9 anysdui-compose-xr)"
  expect fail "BOM check rejects a POM entry at another version" bom_check pom_version
  bom_case lookalike "$(bom_entries "$bom_version" $(bom_without anysdui-runtime))$(bom_entries "$bom_version" anysdui-runtime-extras)"
  expect fail "BOM check rejects a look-alike sibling in the POM" bom_check lookalike
  bom_case under_dependencies
  printf '<project><artifactId>anysdui-bom</artifactId><dependencies>%s</dependencies></project>\n' "$full_entries" > "$fixtures/under_dependencies.pom"
  expect fail "BOM check rejects the full set under dependencies instead of dependencyManagement" bom_check under_dependencies
  bom_case also_dependencies
  printf '<project><artifactId>anysdui-bom</artifactId><dependencyManagement><dependencies>%s</dependencies></dependencyManagement><dependencies>%s</dependencies></project>\n' "$full_entries" "$other_entry" > "$fixtures/also_dependencies.pom"
  expect fail "BOM check rejects a dependency outside dependencyManagement" bom_check also_dependencies
  bom_case module_missing "$full_entries" "$(bom_constraints "$bom_version" $(bom_without anysdui-compose-xr))"
  expect fail "BOM check rejects a .module missing a constraint beside a complete POM" bom_check module_missing
  bom_case module_second "$full_entries" "$full_constraints" "$(bom_constraints "$bom_version" $(bom_without anysdui-compose-xr))"
  expect fail "BOM check rejects a .module whose second variant misses one" bom_check module_second
  bom_case module_dependencies "$full_entries" "" "$full_constraints" ",\"dependencies\":[$full_constraints]"
  expect fail "BOM check rejects a .module listing them under dependencies" bom_check module_dependencies
  bom_case module_also_dependencies "$full_entries" "$full_constraints" "$full_constraints" ",\"dependencies\":[$other_constraint]"
  expect fail "BOM check rejects a .module with dependencies beside the constraints" bom_check module_also_dependencies
  bom_case module_extra_fediim "$full_entries" "$full_constraints,$other_constraint"
  expect fail "BOM check rejects a .module with a non-C7 dev.fediim constraint" bom_check module_extra_fediim
  bom_case module_extra_third "$full_entries" "$full_constraints,$third_constraint"
  expect fail "BOM check rejects a .module with a third-party constraint" bom_check module_extra_third
  bom_case module_version "$full_entries" "$(bom_constraints "$bom_version" $(bom_without anysdui-compose-xr)),$(bom_constraints 9.9.9 anysdui-compose-xr)"
  expect fail "BOM check rejects a .module constraint at another version" bom_check module_version
  bom_case module_shape "$full_entries" "$full_constraints,{\"group\":\"x\",\"module\":\"y\",\"version\":{\"strictly\":\"2\",\"requires\":\"2\"}}"
  expect fail "BOM check rejects a .module constraint of another shape" bom_check module_shape
  bom_case module_rich "$full_entries" "$(bom_constraints "$bom_version" $(bom_without anysdui-compose-xr)),{\"group\":\"dev.fediim\",\"module\":\"anysdui-compose-xr\",\"version\":{\"requires\":\"$bom_version\",\"prefers\":\"$bom_version\"}}"
  expect fail "BOM check rejects a .module constraint with a richer version" bom_check module_rich
  bom_case pom_duplicate "$full_entries$(bom_entries "$bom_version" anysdui-runtime)"
  expect fail "BOM check rejects a POM listing an entry twice" bom_check pom_duplicate
  bom_case no_variants
  printf '{"formatVersion":"1.1","variants":[]}\n' > "$fixtures/no_variants.module"
  expect fail "BOM check rejects a .module with no variants" bom_check no_variants
  expect fail "BOM check rejects a missing POM" check_bom_constraints "$fixtures/nope.pom" "$fixtures/full.module" "$bom_version" "${all[@]}"
  expect fail "BOM check rejects a missing .module" check_bom_constraints "$fixtures/full.pom" "$fixtures/nope.module" "$bom_version" "${all[@]}"
  local dropped
  for dropped in "${all[@]}"; do
    bom_case "drop_$dropped" "$(bom_entries "$bom_version" $(bom_without "$dropped"))" "$(bom_constraints "$bom_version" $(bom_without "$dropped"))" "$(bom_constraints "$bom_version" $(bom_without "$dropped"))"
    expect fail "BOM check rejects a POM and .module without $dropped" bom_check "drop_$dropped"
  done
  mkdir "$fixtures/pack_ok" "$fixtures/pack_sources" "$fixtures/pack_javadoc" "$fixtures/pack_jar" "$fixtures/pack_none"
  local pack
  for pack in pack_ok pack_sources pack_javadoc; do
    printf '<project><packaging>pom</packaging></project>\n' > "$fixtures/$pack/anysdui-bom-$bom_version.pom"
  done
  printf '<project><packaging>jar</packaging></project>\n' > "$fixtures/pack_jar/anysdui-bom-$bom_version.pom"
  printf '<project></project>\n' > "$fixtures/pack_none/anysdui-bom-$bom_version.pom"
  touch "$fixtures/pack_sources/anysdui-bom-$bom_version-sources.jar" "$fixtures/pack_javadoc/anysdui-bom-$bom_version-javadoc.jar"
  expect pass "BOM packaging check accepts a pom-packaged POM with no jar" check_bom_packaging "$fixtures/pack_ok" "$bom_version"
  expect fail "BOM packaging check rejects a sources jar" check_bom_packaging "$fixtures/pack_sources" "$bom_version"
  expect fail "BOM packaging check rejects a javadoc jar" check_bom_packaging "$fixtures/pack_javadoc" "$bom_version"
  expect fail "BOM packaging check rejects jar packaging" check_bom_packaging "$fixtures/pack_jar" "$bom_version"
  expect fail "BOM packaging check rejects a POM with no packaging element" check_bom_packaging "$fixtures/pack_none" "$bom_version"
  # Reference ABI dump coverage checks (DST-02).
  abi_seed() {
    local dst="$1" mod
    rm -rf "$dst"
    for mod in "${EXPECTED_MODULES[@]}"; do
      if [[ "$mod" == "anysdui-processor" ]]; then
        mkdir -p "$dst/$mod/api"
        printf 'public final class Example {}\n' > "$dst/$mod/api/$mod.api"
      else
        mkdir -p "$dst/$mod/api/jvm" "$dst/$mod/api/android"
        printf '// Targets: [iosArm64, iosSimulatorArm64, js, wasmJs]\n' > "$dst/$mod/api/$mod.klib.api"
        printf 'public final class Example {}\n' > "$dst/$mod/api/jvm/$mod.api"
        printf 'public final class Example {}\n' > "$dst/$mod/api/android/$mod.api"
      fi
    done
  }
  abi_seed "$fixtures/abi_ok"
  expect pass "ABI dump check accepts complete 20-module dump set" check_abi_dumps "$fixtures/abi_ok"
  abi_seed "$fixtures/abi_no_dir" && rm -rf "$fixtures/abi_no_dir/anysdui-a2a/api"
  expect fail "ABI dump check rejects a missing api/ directory" check_abi_dumps "$fixtures/abi_no_dir"
  abi_seed "$fixtures/abi_no_jvm" && rm -f "$fixtures/abi_no_jvm/anysdui-a2a/api/jvm/anysdui-a2a.api"
  expect fail "ABI dump check rejects a missing jvm .api dump" check_abi_dumps "$fixtures/abi_no_jvm"
  abi_seed "$fixtures/abi_no_klib" && rm -f "$fixtures/abi_no_klib/anysdui-a2a/api/anysdui-a2a.klib.api"
  expect fail "ABI dump check rejects a missing .klib.api dump" check_abi_dumps "$fixtures/abi_no_klib"
  abi_seed "$fixtures/abi_bad_targets" && printf '// Targets: [js, wasmJs]\n' > "$fixtures/abi_bad_targets/anysdui-a2a/api/anysdui-a2a.klib.api"
  expect fail "ABI dump check rejects a dropped klib target" check_abi_dumps "$fixtures/abi_bad_targets"
  abi_seed "$fixtures/abi_extra" && touch "$fixtures/abi_extra/anysdui-a2a/api/unexpected.api"
  expect fail "ABI dump check rejects an unexpected extra dump" check_abi_dumps "$fixtures/abi_extra"
  abi_seed "$fixtures/abi_bom" && mkdir -p "$fixtures/abi_bom/$BOM_MODULE/api"
  expect fail "ABI dump check rejects an api/ dir in pom-only BOM" check_abi_dumps "$fixtures/abi_bom"
  abi_seed "$fixtures/abi_leak" && printf 'public final class ExpressionEvaluator {}\n' > "$fixtures/abi_leak/anysdui-validation/api/jvm/anysdui-validation.api"
  expect fail "ABI dump check rejects a leaked @AnysduiInternalApi symbol" check_abi_dumps "$fixtures/abi_leak"
  # Maven Central guard checks (#1671).
  guard_seed() {
    local dst="$1"
    rm -rf "$dst"
    mkdir -p "$dst/.github/workflows" "$dst/docs/guides/release"
    cat > "$dst/.github/workflows/publish-release.yml" <<'EOF'
on:
  push:
    tags:
      - 'v*'
  workflow_dispatch:
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache --console=plain
EOF
    printf 'Run `./gradlew publishAndReleaseToMavenCentral --no-configuration-cache` on release tags.\n' > "$dst/docs/guides/release/publishing.md"
    printf 'on: push\njobs:\n  check:\n    steps:\n      - run: ./gradlew check\n' > "$dst/.github/workflows/build.yml"
    printf 'on: workflow_dispatch\njobs:\n  pub:\n    steps:\n      - run: ./gradlew publishAllPublicationsToGitHubPackagesRepository\n' > "$dst/.github/workflows/publish-snapshot.yml"
    printf 'check:\n\t./gradlew check\n' > "$dst/Makefile"
    printf 'mavenPublishing { publishToMavenCentral() }\n' > "$dst/build.gradle.kts"
  }
  guard_seed "$fixtures/guard_ok"
  expect pass "Central guard allows tag-gated publish-release.yml and publishing.md" check_no_central_invocation "$fixtures/guard_ok"
  guard_seed "$fixtures/guard_build"
  printf '      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache\n' >> "$fixtures/guard_build/.github/workflows/build.yml"
  expect fail "Central guard rejects publishAndReleaseToMavenCentral in build.yml" check_no_central_invocation "$fixtures/guard_build"
  guard_seed "$fixtures/guard_snapshot"
  printf '      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache\n' >> "$fixtures/guard_snapshot/.github/workflows/publish-snapshot.yml"
  expect fail "Central guard rejects publishAndReleaseToMavenCentral in publish-snapshot.yml" check_no_central_invocation "$fixtures/guard_snapshot"
  guard_seed "$fixtures/guard_makefile"
  printf 'release:\n\t./gradlew publishAndReleaseToMavenCentral\n' >> "$fixtures/guard_makefile/Makefile"
  expect fail "Central guard rejects publishAndReleaseToMavenCentral in Makefile" check_no_central_invocation "$fixtures/guard_makefile"
  guard_seed "$fixtures/guard_wrong_task"
  sed 's/publishAndReleaseToMavenCentral/publishToMavenCentral/' "$fixtures/guard_ok/.github/workflows/publish-release.yml" > "$fixtures/guard_wrong_task/.github/workflows/publish-release.yml"
  expect fail "Central guard rejects publishToMavenCentral in publish-release.yml" check_no_central_invocation "$fixtures/guard_wrong_task"
  guard_seed "$fixtures/guard_dispatch_ok"
  cat > "$fixtures/guard_dispatch_ok/.github/workflows/publish-release.yml" <<'EOF'
on: workflow_dispatch
# on:
#   push:
#     tags:
#       - 'v*'
#   pull_request:
jobs:
  publish:
    if: startsWith(github.ref, 'refs/tags/v')
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect pass "Central guard allows a dispatch-only publish-release.yml with commented-out push triggers" check_no_central_invocation "$fixtures/guard_dispatch_ok"
  guard_seed "$fixtures/guard_bare_push"
  cat > "$fixtures/guard_bare_push/.github/workflows/publish-release.yml" <<'EOF'
on:
  push:
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard rejects a bare push trigger without a tags filter" check_no_central_invocation "$fixtures/guard_bare_push"
  guard_seed "$fixtures/guard_bare_push_scalar"
  cat > "$fixtures/guard_bare_push_scalar/.github/workflows/publish-release.yml" <<'EOF'
on: push
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard rejects 'on: push' without a tags filter" check_no_central_invocation "$fixtures/guard_bare_push_scalar"
  guard_seed "$fixtures/guard_no_trigger"
  cat > "$fixtures/guard_no_trigger/.github/workflows/publish-release.yml" <<'EOF'
on:
  schedule:
    - cron: '0 0 * * 0'
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard rejects a release workflow with neither tag push nor dispatch" check_no_central_invocation "$fixtures/guard_no_trigger"
  guard_seed "$fixtures/guard_dispatch_comment_only"
  cat > "$fixtures/guard_dispatch_comment_only/.github/workflows/publish-release.yml" <<'EOF'
# on: workflow_dispatch
on:
  schedule:
    - cron: '0 0 * * 0'
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard ignores workflow_dispatch that appears only in a comment" check_no_central_invocation "$fixtures/guard_dispatch_comment_only"
  guard_seed "$fixtures/guard_dispatch_in_if"
  cat > "$fixtures/guard_dispatch_in_if/.github/workflows/publish-release.yml" <<'EOF'
on:
  schedule:
    - cron: '0 0 * * 0'
jobs:
  publish:
    if: github.event_name == 'workflow_dispatch'
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard ignores workflow_dispatch that appears only in an if: expression" check_no_central_invocation "$fixtures/guard_dispatch_in_if"
  guard_seed "$fixtures/guard_dispatch_in_run"
  cat > "$fixtures/guard_dispatch_in_run/.github/workflows/publish-release.yml" <<'EOF'
on:
  schedule:
    - cron: '0 0 * * 0'
jobs:
  publish:
    steps:
      - run: echo workflow_dispatch
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard ignores workflow_dispatch that appears only in a run: step" check_no_central_invocation "$fixtures/guard_dispatch_in_run"
  guard_seed "$fixtures/guard_dispatch_no_check"
  cat > "$fixtures/guard_dispatch_no_check/.github/workflows/publish-release.yml" <<'EOF'
on: workflow_dispatch
jobs:
  publish:
    steps:
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard rejects a dispatch workflow without --check-release" check_no_central_invocation "$fixtures/guard_dispatch_no_check"
  guard_seed "$fixtures/guard_dispatch_branches"
  cat > "$fixtures/guard_dispatch_branches/.github/workflows/publish-release.yml" <<'EOF'
on:
  workflow_dispatch:
  push:
    branches: [main]
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard rejects a dispatch workflow with a branches filter" check_no_central_invocation "$fixtures/guard_dispatch_branches"
  guard_seed "$fixtures/guard_pr"
  cat > "$fixtures/guard_pr/.github/workflows/publish-release.yml" <<'EOF'
on:
  pull_request:
  push:
    tags:
      - 'v*'
jobs:
  publish:
    steps:
      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"
      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache
EOF
  expect fail "Central guard rejects publish-release.yml with pull_request trigger" check_no_central_invocation "$fixtures/guard_pr"
  # Writes publish-release.yml from the given on: lines plus the standard checked publish job (#1707 review).
  guard_release_on() {
    guard_seed "$1"
    { printf '%s\n' "$2"; printf '%s\n' 'jobs:' '  publish:' '    steps:' \
      '      - run: tools/verify-publication.sh --check-release "$RELEASE_TAG"' \
      '      - run: ./gradlew publishAndReleaseToMavenCentral --no-configuration-cache'; } \
      > "$1/.github/workflows/publish-release.yml"
  }
  guard_release_on "$fixtures/guard_flow_push" 'on: [push, workflow_dispatch]'
  expect fail "Central guard rejects 'on: [push, workflow_dispatch]'" check_no_central_invocation "$fixtures/guard_flow_push"
  guard_release_on "$fixtures/guard_push_wrong_tag" $'on:\n  push:\n    tags: [\'release-*\']\n  workflow_dispatch:'
  expect fail "Central guard rejects a push trigger whose tags filter is not v*" check_no_central_invocation "$fixtures/guard_push_wrong_tag"
  guard_release_on "$fixtures/guard_push_flow_tags_ok" $'on:\n  push:\n    tags: [\'v*\']  # release tags\n  workflow_dispatch:'
  expect pass "Central guard allows a push trigger with a flow tags: ['v*'] filter" check_no_central_invocation "$fixtures/guard_push_flow_tags_ok"
  guard_release_on "$fixtures/guard_tags_in_string" $'on:\n  push:\n  workflow_dispatch:\n    inputs:\n      tag:\n        description: "tags: [\'v*\']"'
  expect fail "Central guard does not let a string supply the push tags filter" check_no_central_invocation "$fixtures/guard_tags_in_string"
  guard_release_on "$fixtures/guard_tags_in_flow_string" $'on: {push: {}, workflow_dispatch: {inputs: {t: {description: "tags: [\'v*\']"}}}}'
  expect fail "Central guard does not let a flow-map string supply the push tags filter" check_no_central_invocation "$fixtures/guard_tags_in_flow_string"
  guard_release_on "$fixtures/guard_tags_extra_item" $'on:\n  push:\n    tags:\n      - \'v*\'\n      - \'*\'\n  workflow_dispatch:'
  expect fail "Central guard rejects a tags list with an item beside v*" check_no_central_invocation "$fixtures/guard_tags_extra_item"
  guard_release_on "$fixtures/guard_push_other_trigger" $'on:\n  push:\n    tags:\n      - \'v*\'\n  issue_comment:'
  expect fail "Central guard rejects a v* push beside a trigger other than workflow_dispatch" check_no_central_invocation "$fixtures/guard_push_other_trigger"
  guard_release_on "$fixtures/guard_tags_duplicate_key" $'on:\n  push:\n    tags: [\'v*\']\n    tags:'
  expect fail "Central guard rejects a push with a second tags: key" check_no_central_invocation "$fixtures/guard_tags_duplicate_key"
  guard_release_on "$fixtures/guard_push_extra_filter" $'on:\n  push:\n    tags: [\'v*\']\n    paths: [\'**\']'
  expect fail "Central guard rejects a v* push with a filter other than tags" check_no_central_invocation "$fixtures/guard_push_extra_filter"
  guard_release_on "$fixtures/guard_push_pr_review" $'on:\n  push:\n    tags: [\'v*\']\n  pull_request_review:'
  expect fail "Central guard rejects a v* push beside pull_request_review" check_no_central_invocation "$fixtures/guard_push_pr_review"
  guard_release_on "$fixtures/guard_flow_close_col0" $'on:\n  workflow_dispatch:\n    inputs: {\n}\n  issue_comment:'
  expect fail "Central guard rejects a flow collection closing in column 0 inside on:" check_no_central_invocation "$fixtures/guard_flow_close_col0"
  guard_release_on "$fixtures/guard_quoted_col0" $'on:\n  workflow_dispatch:\n    inputs:\n      t:\n        description: "x\n"\n  issue_comment:'
  expect fail "Central guard rejects a quoted scalar continuing in column 0 inside on:" check_no_central_invocation "$fixtures/guard_quoted_col0"
  guard_release_on "$fixtures/guard_push_workflow_run" $'on:\n  push:\n    tags: [\'v*\']\n  workflow_run:\n    workflows: [build]'
  expect fail "Central guard rejects a v* push beside workflow_run" check_no_central_invocation "$fixtures/guard_push_workflow_run"
  guard_release_on "$fixtures/guard_tags_v_star_star" $'on:\n  push:\n    tags:\n      - v**'
  expect fail "Central guard rejects a push tags filter wider than v*" check_no_central_invocation "$fixtures/guard_tags_v_star_star"
  guard_release_on "$fixtures/guard_flow_pr" 'on: [workflow_dispatch, pull_request]'
  expect fail "Central guard rejects 'on: [workflow_dispatch, pull_request]'" check_no_central_invocation "$fixtures/guard_flow_pr"
  guard_release_on "$fixtures/guard_flow_map_pr" "on: {push: {tags: ['v*']}, pull_request: {}}"
  expect fail "Central guard rejects a flow-map v* push beside pull_request" check_no_central_invocation "$fixtures/guard_flow_map_pr"
  guard_release_on "$fixtures/guard_list_prt" $'on:\n  - workflow_dispatch\n  - pull_request_target'
  expect fail "Central guard rejects a block-list on: with pull_request_target" check_no_central_invocation "$fixtures/guard_list_prt"
  guard_release_on "$fixtures/guard_dispatch_and_push" $'on:\n  workflow_dispatch:\n  push:'
  expect fail "Central guard rejects a bare push: beside workflow_dispatch:" check_no_central_invocation "$fixtures/guard_dispatch_and_push"
  guard_release_on "$fixtures/guard_quoted_push" $'on:\n  workflow_dispatch:\n  "push": {}'
  expect fail "Central guard rejects a quoted \"push\" key beside workflow_dispatch:" check_no_central_invocation "$fixtures/guard_quoted_push"
  guard_release_on "$fixtures/guard_hash_in_string" 'on: {workflow_dispatch: {inputs: {n: {description: "#"}}}, push: {}}'
  expect fail "Central guard does not let a '#' inside a string hide a push trigger" check_no_central_invocation "$fixtures/guard_hash_in_string"
  guard_release_on "$fixtures/guard_flow_other" 'on: [workflow_dispatch, issue_comment]'
  expect fail "Central guard rejects workflow_dispatch combined with another trigger" check_no_central_invocation "$fixtures/guard_flow_other"
  guard_release_on "$fixtures/guard_dispatch_in_string" 'on: {schedule: [{cron: "workflow_dispatch"}]}'
  expect fail "Central guard ignores workflow_dispatch that appears only inside a string" check_no_central_invocation "$fixtures/guard_dispatch_in_string"
  guard_release_on "$fixtures/guard_block_dispatch_ok" $'on:\n  workflow_dispatch:\n    inputs:\n      tag:\n        description: Release tag'
  expect pass "Central guard allows a block on: whose only key is workflow_dispatch" check_no_central_invocation "$fixtures/guard_block_dispatch_ok"
  guard_release_on "$fixtures/guard_step_push_ok" 'on: workflow_dispatch'
  printf '      - with:\n          push: true\n' >> "$fixtures/guard_step_push_ok/.github/workflows/publish-release.yml"
  expect pass "Central guard ignores push: inside a step outside the on: block" check_no_central_invocation "$fixtures/guard_step_push_ok"
  guard_release_on "$fixtures/guard_dq_key_col0" $'on:\n  workflow_dispatch:\n    inputs:\n      t:\n        description: "x\nname: z"\n  issue_comment:'
  expect fail "Central guard rejects a double-quoted scalar closing on a key-shaped column-0 line" check_no_central_invocation "$fixtures/guard_dq_key_col0"
  guard_release_on "$fixtures/guard_sq_key_col0" $'on:\n  workflow_dispatch:\n    inputs:\n      t:\n        description: \'x\nname: z\'\n  issue_comment:'
  expect fail "Central guard rejects a single-quoted scalar closing on a key-shaped column-0 line" check_no_central_invocation "$fixtures/guard_sq_key_col0"
  guard_release_on "$fixtures/guard_wd_quote_key_col0" $'on:\n  push:\n    tags: [\'v*\']\n  workflow_dispatch:\n    inputs:\n      t:\n        description: "x\nname: z"\n  issue_comment:'
  expect fail "Central guard rejects a quoted dispatch input closing on a key-shaped column-0 line beside a v* push" check_no_central_invocation "$fixtures/guard_wd_quote_key_col0"
  guard_release_on "$fixtures/guard_flow_key_col0" $'on:\n  workflow_dispatch:\n    inputs: {\nname: 1}\n  issue_comment:'
  expect fail "Central guard rejects a flow mapping closing on a key-shaped column-0 line" check_no_central_invocation "$fixtures/guard_flow_key_col0"
  guard_release_on "$fixtures/guard_decoy_on" $'name: "Release\non: workflow_dispatch\nx: y"\n"on":\n  schedule:\n    - cron: \'0 0 * * *\''
  expect fail "Central guard rejects a decoy on: inside a string beside a quoted \"on\" key" check_no_central_invocation "$fixtures/guard_decoy_on"
  guard_release_on "$fixtures/guard_cr_split" $'on:\n  workflow_dispatch:\n    inputs:\n      n:\n        description: x\r  push:'
  expect fail "Central guard rejects a CR that starts a hidden trigger line" check_no_central_invocation "$fixtures/guard_cr_split"
  guard_release_on "$fixtures/guard_cr_prt" $'on:\n  workflow_dispatch:\n    inputs:\n      n:\n        description: x\r  pull_request_target:'
  expect fail "Central guard rejects a CR that hides pull_request_target" check_no_central_invocation "$fixtures/guard_cr_prt"
  guard_release_on "$fixtures/guard_cr_push_comment" $'on:\n  push:\n    tags: [\'v*\'] # x\r  issue_comment:'
  expect fail "Central guard rejects a CR inside a push tags comment" check_no_central_invocation "$fixtures/guard_cr_push_comment"
  guard_release_on "$fixtures/guard_ls_split" "$(printf 'on:\n  workflow_dispatch:\n    inputs:\n      n:\n        description: x\342\200\250  issue_comment:')"
  expect fail "Central guard rejects a Unicode line separator that starts a hidden trigger line" check_no_central_invocation "$fixtures/guard_ls_split"
  guard_release_on "$fixtures/guard_true_key" $'on: workflow_dispatch\ntrue:\n  schedule:\n    - cron: \'0 0 * * *\''
  expect fail "Central guard rejects a top-level key outside the documented workflow keys" check_no_central_invocation "$fixtures/guard_true_key"
  guard_seed "$fixtures/guard_indented_root_push"
  printf '%s\n' '  name: "Release' 'on:' ' workflow_dispatch:' 'jobs: x"' '  on:' '    push:' '  jobs:' '    publish:' \
    '      steps:' '        - run: tools/verify-publication.sh --check-release v1' \
    '        - run: ./gradlew publishAndReleaseToMavenCentral' > "$fixtures/guard_indented_root_push/.github/workflows/publish-release.yml"
  expect fail "Central guard rejects an indented root whose scalar hides a bare push behind a decoy dispatch" check_no_central_invocation "$fixtures/guard_indented_root_push"
  guard_seed "$fixtures/guard_indented_root_comment"
  printf '%s\n' ' name: "x' 'on:' '  workflow_dispatch:' 'jobs: y"' ' on:' '   issue_comment:' ' jobs:' '   publish:' \
    '     steps:' '       - run: tools/verify-publication.sh --check-release v1' \
    '       - run: ./gradlew publishAndReleaseToMavenCentral' > "$fixtures/guard_indented_root_comment/.github/workflows/publish-release.yml"
  expect fail "Central guard rejects an indented root whose scalar hides issue_comment behind a decoy dispatch" check_no_central_invocation "$fixtures/guard_indented_root_comment"
  guard_seed "$fixtures/guard_wiring"
  printf 'tasks.named("publish") { dependsOn("publishAndReleaseToMavenCentral") }\n' >> "$fixtures/guard_wiring/build.gradle.kts"
  expect fail "Central guard rejects Gradle task wiring to Maven Central" check_no_central_invocation "$fixtures/guard_wiring"
  rm -rf "$fixtures"
  "$REPO_ROOT/tools/verify-api-scopes.sh" --self-test || failures=$((failures + 1))
  [[ "$failures" -eq 0 ]] || fail "$failures self-test case(s) failed"
}

check_abi_dumps() {
  local root="${1:-$REPO_ROOT}" module api_dir actual expected leak_hits
  for module in "${EXPECTED_MODULES[@]}"; do
    api_dir="$root/$module/api"
    if [[ ! -d "$api_dir" ]]; then
      echo "FAIL: missing ABI dump directory: $module/api" >&2
      return 1
    fi
    if [[ "$module" == "anysdui-processor" ]]; then
      expected="$module.api"
    else
      # AGP 9.5's androidMultiplatformLibrary target adds an android/ dump (#1987).
      expected="$(printf '%s\n' "$module.klib.api" "jvm/$module.api" "android/$module.api" | LC_ALL=C sort)"
      grep -q '^// Targets: \[iosArm64, iosSimulatorArm64, js, wasmJs\]$' "$api_dir/$module.klib.api" 2>/dev/null || {
        echo "FAIL: $module/api/$module.klib.api missing expected target header [iosArm64, iosSimulatorArm64, js, wasmJs]" >&2
        return 1
      }
    fi
    actual="$(cd "$api_dir" && find . -type f \( -name '*.api' -o -name '*.klib.api' \) | sed 's|^\./||' | LC_ALL=C sort)"
    if [[ "$actual" != "$expected" ]]; then
      echo "FAIL: $module/api dump set mismatch: expected [$expected], got [$actual]" >&2
      return 1
    fi
  done
  if [[ -d "$root/$BOM_MODULE/api" ]]; then
    echo "FAIL: pom-only $BOM_MODULE must not have an api/ dump directory" >&2
    return 1
  fi
  leak_hits="$(for module in "${EXPECTED_MODULES[@]}"; do
    find "$root/$module/api" -type f -exec grep -HnE 'ExpressionEvaluator|RegexMatcher|UndecodableFrameError|ComponentDecl|FunctionDecl|MAX_DIAGNOSTIC_ERROR_CHARS|MAX_SENT_MESSAGES|MAX_ECHOED_ID_LENGTH|checkComponentTheme' {} + 2>/dev/null
    [[ "$module" == "anysdui-validation" ]] || find "$root/$module/api" -type f -exec grep -Hn 'AnysduiInternalApi' {} + 2>/dev/null
  done || true)"
  if [[ -n "$leak_hits" ]]; then
    echo "FAIL: @AnysduiInternalApi declaration leaked into ABI dump:"$'\n'"$leak_hits" >&2
    return 1
  fi
}

read_version_name() {
  local version
  version="$(grep -E '^VERSION_NAME=' gradle.properties | cut -d= -f2)"
  [[ -n "$version" ]] || fail "VERSION_NAME is missing from gradle.properties"
  echo "$version"
}

# The version checks run before the guard and before any Gradle call, so CI fails fast on them.
case "$MODE" in
  --self-test-checks)
    self_test_checks
    exit 0
    ;;
  --check-abi-dumps)
    check_abi_dumps "$REPO_ROOT" || exit 1
    echo "OK: ABI reference dumps complete across ${#EXPECTED_MODULES[@]} modules (anysdui-bom excluded)"
    exit 0
    ;;
  --check-snapshot)
    check_snapshot_version "$(read_version_name)" || exit 1
    echo "OK: VERSION_NAME is a SNAPSHOT"
    exit 0
    ;;
  --check-release)
    check_release_version "$MODE_ARG" "$(read_version_name)" || exit 1
    echo "OK: tag $MODE_ARG matches the release VERSION_NAME"
    exit 0
    ;;
esac

guard_no_central_invocation
[[ "$MODE" == "--guard-only" ]] && exit 0

VERSION_NAME="$(read_version_name)"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# Signing stays opt-in: clear anything inherited so only the mode below decides.
unset ORG_GRADLE_PROJECT_signAllPublications ORG_GRADLE_PROJECT_signingInMemoryKey \
  ORG_GRADLE_PROJECT_signingInMemoryKeyId ORG_GRADLE_PROJECT_signingInMemoryKeyPassword

publish() {
  local repo="$1"
  shift
  ./gradlew publishToMavenLocal "-Dmaven.repo.local=$repo" --console=plain "$@"
}

# Every artifact file a consumer or Central reads, excluding signatures, checksums and Maven metadata.
artifact_files() {
  find "$1" -type f \( -name '*.jar' -o -name '*.klib' -o -name '*.aar' -o -name '*.pom' -o -name '*.module' \)
}

check_module_set() {
  local repo="$1"
  [[ -d "$repo/dev/fediim" ]] || fail "nothing was published under dev/fediim"
  local stray
  stray="$(find "$repo" -name '*.pom' -not -path "$repo/dev/fediim/*")"
  [[ -z "$stray" ]] || fail "artifacts published outside dev.fediim:"$'\n'"$stray"

  local suffix_pattern actual expected
  suffix_pattern="$(IFS='|'; echo "${KMP_SUFFIXES[*]}")"
  actual="$(ls "$repo/dev/fediim" | sed -E "s/-($suffix_pattern)\$//" | sort -u)"
  expected="$(printf '%s\n' "${EXPECTED_MODULES[@]}" "$BOM_MODULE" | sort)"
  [[ "$actual" == "$expected" ]] || fail "published module set differs"$'\n'"expected:"$'\n'"$expected"$'\n'"actual:"$'\n'"$actual"
  echo "OK: exactly the ${#EXPECTED_MODULES[@]} library modules and $BOM_MODULE are published"
}

check_publications() {
  local repo="$1" version="$2"
  local module suffix dir
  for module in "${EXPECTED_MODULES[@]}"; do
    dir="$repo/dev/fediim/$module/$version"
    [[ -f "$dir/$module-$version.module" ]] || fail "$module has no Gradle module metadata"
    [[ "$module" == "anysdui-processor" ]] && continue
    for suffix in "${KMP_SUFFIXES[@]}"; do
      [[ -d "$repo/dev/fediim/$module-$suffix/$version" ]] || fail "$module has no $suffix publication"
    done
  done
  echo "OK: every KMP module publishes ${KMP_SUFFIXES[*]} and root metadata"

  local pom publication_dir name element
  while IFS= read -r pom; do
    publication_dir="$(dirname "$pom")"
    name="$(basename "$pom" .pom)"
    if [[ "$name" != "$BOM_MODULE-$version" ]]; then
      [[ -f "$publication_dir/$name-sources.jar" ]] || fail "$name has no sources jar"
      [[ -f "$publication_dir/$name-javadoc.jar" ]] || fail "$name has no javadoc jar"
    fi
    for element in name description url licenses scm developers; do
      grep -q "<$element>" "$pom" || fail "$name.pom has no <$element>"
    done
  done < <(find "$repo/dev/fediim" -name "*-$version.pom")
  echo "OK: every publication has a complete POM, and every one but $BOM_MODULE has sources and javadoc jars"

  check_bom_packaging "$repo/dev/fediim/$BOM_MODULE/$version" "$version" || exit 1
  check_bom_constraints "$repo/dev/fediim/$BOM_MODULE/$version/$BOM_MODULE-$version.pom" \
    "$repo/dev/fediim/$BOM_MODULE/$version/$BOM_MODULE-$version.module" "$version" "${EXPECTED_MODULES[@]}" || exit 1
  echo "OK: $BOM_MODULE is pom-packaged with no jar and constrains exactly the C7 libraries at $version"

  "$REPO_ROOT/tools/verify-api-scopes.sh" "$repo" "$version" "${EXPECTED_MODULES[@]}" || exit 1

  # The agent SDK's public API names RcCatalog (validation) and A2uiMessage (protocol): C7's api rule (RFC-0008 §9).
  local artifact
  for artifact in anysdui-validation anysdui-protocol; do
    check_dependency_scope "$repo/dev/fediim/anysdui-agent-jvm/$version/anysdui-agent-jvm-$version.pom" "$artifact" compile || exit 1
  done
  echo "OK: anysdui-agent lists anysdui-validation and anysdui-protocol at compile scope"

  # The runtime, the agent SDK and what they depend on carry no Ktor (#902): a host that brings another Ktor
  # version, or none, must not inherit one. Protocol, validation and agent are the SDK's whole project closure.
  # Every publication is read, POM and Gradle module metadata: an engine belongs to one target's source set.
  local module publication
  for module in anysdui-protocol anysdui-validation anysdui-runtime anysdui-agent; do
    for publication in "$module" "${KMP_SUFFIXES[@]/#/$module-}"; do
      check_no_dependency_group "$repo/dev/fediim/$publication/$version/$publication-$version.pom" io.ktor || exit 1
      check_no_module_group "$repo/dev/fediim/$publication/$version/$publication-$version.module" io.ktor || exit 1
    done
  done
  echo "OK: no publication of anysdui-protocol, anysdui-validation, anysdui-runtime or anysdui-agent lists an io.ktor dependency"

  # anysdui-validation is what a consumer takes to validate without a UI toolkit (RFC-0009): no publication
  # of it may list a Compose dependency, at any scope.
  for publication in anysdui-validation "${KMP_SUFFIXES[@]/#/anysdui-validation-}"; do
    check_no_dependency_group "$repo/dev/fediim/$publication/$version/$publication-$version.pom" "$COMPOSE_GROUPS" || exit 1
    check_no_module_group "$repo/dev/fediim/$publication/$version/$publication-$version.module" "$COMPOSE_GROUPS" || exit 1
  done
  echo "OK: no publication of anysdui-validation lists a Compose dependency"

  # No publication of the agent SDK lists a Compose dependency or the runtime, at any scope (RFC-0009 D4).
  # Direct entries only: what its other dependencies bring is theirs to check (anysdui-validation above).
  for publication in anysdui-agent "${KMP_SUFFIXES[@]/#/anysdui-agent-}"; do
    check_no_dependency_group "$repo/dev/fediim/$publication/$version/$publication-$version.pom" "$COMPOSE_GROUPS" || exit 1
    check_no_module_group "$repo/dev/fediim/$publication/$version/$publication-$version.module" "$COMPOSE_GROUPS" || exit 1
    check_no_dependency_artifact "$repo/dev/fediim/$publication/$version/$publication-$version.pom" "$RUNTIME_ARTIFACTS" || exit 1
    check_no_module_artifact "$repo/dev/fediim/$publication/$version/$publication-$version.module" "$RUNTIME_ARTIFACTS" || exit 1
  done
  echo "OK: no publication of anysdui-agent lists a Compose dependency or anysdui-runtime"

  # The runtime's public signatures name the moved types (CatalogValidator, ModifierOp): C7's api rule.
  check_dependency_scope "$repo/dev/fediim/anysdui-runtime-jvm/$version/anysdui-runtime-jvm-$version.pom" anysdui-validation compile || exit 1
  echo "OK: anysdui-runtime lists anysdui-validation at compile scope"

  # WebSocketTransport's constructor and ModelAssetLoader's name HttpClient: C7's api rule.
  for artifact in anysdui-runtime ktor-client-core; do
    check_dependency_scope "$repo/dev/fediim/anysdui-transport-ktor-jvm/$version/anysdui-transport-ktor-jvm-$version.pom" "$artifact" compile || exit 1
  done
  check_dependency_scope "$repo/dev/fediim/anysdui-compose-3d-jvm/$version/anysdui-compose-3d-jvm-$version.pom" ktor-client-core compile || exit 1
  echo "OK: anysdui-transport-ktor and anysdui-compose-3d list ktor-client-core at compile scope"

  # LocalImageHttpClient (@AnysduiInternalApi) names HttpClient: C7's api rule for anysdui-compose-basic (#1642).
  check_dependency_scope "$repo/dev/fediim/anysdui-compose-basic-jvm/$version/anysdui-compose-basic-jvm-$version.pom" ktor-client-core compile || exit 1
  echo "OK: anysdui-compose-basic lists ktor-client-core at compile scope"

  # androidx.media3 is confined to anysdui-compose-media on Android (C7, #1446): the basic catalog and every
  # non-Android publication of the media module carry none, and the Android POM lists it at runtime scope.
  for publication in anysdui-compose-basic "${KMP_SUFFIXES[@]/#/anysdui-compose-basic-}" \
    anysdui-compose-media "${KMP_SUFFIXES[@]/#/anysdui-compose-media-}"; do
    [[ "$publication" == anysdui-compose-media-android ]] && continue
    check_no_dependency_group "$repo/dev/fediim/$publication/$version/$publication-$version.pom" 'androidx[.]media3' || exit 1
    check_no_module_group "$repo/dev/fediim/$publication/$version/$publication-$version.module" 'androidx[.]media3' || exit 1
  done
  for artifact in media3-exoplayer media3-ui; do
    check_dependency_scope "$repo/dev/fediim/anysdui-compose-media-android/$version/anysdui-compose-media-android-$version.pom" "$artifact" runtime || exit 1
  done
  echo "OK: only anysdui-compose-media-android lists androidx.media3, at runtime scope"

  # androidx.xr is confined to anysdui-compose-xr on Android (C7, PR #1542): no other publication of any
  # published module carries it, and the XR Android POM lists compose and scenecore at runtime scope.
  # A target a module does not publish (the processor is JVM only) has no POM and is skipped; check_module_set
  # already fails on a missing module.
  for module in "${EXPECTED_MODULES[@]}"; do
    for publication in "$module" "${KMP_SUFFIXES[@]/#/$module-}"; do
      [[ "$publication" == anysdui-compose-xr-android ]] && continue
      [[ -f "$repo/dev/fediim/$publication/$version/$publication-$version.pom" ]] || continue
      check_no_dependency_group "$repo/dev/fediim/$publication/$version/$publication-$version.pom" 'androidx[.]xr([.][A-Za-z0-9_.-]*)?' || exit 1
      check_no_module_group "$repo/dev/fediim/$publication/$version/$publication-$version.module" 'androidx[.]xr([.][A-Za-z0-9_.-]*)?' || exit 1
    done
  done
  for artifact in compose scenecore; do
    check_dependency_scope "$repo/dev/fediim/anysdui-compose-xr-android/$version/anysdui-compose-xr-android-$version.pom" "$artifact" runtime || exit 1
  done
  echo "OK: only anysdui-compose-xr-android lists androidx.xr, at runtime scope"

  # org.jetbrains:markdown is confined to anysdui-compose-markdown (C7, #1640): no publication of another module
  # lists a markdown artifact, and the JVM POM of that module lists it at runtime scope.
  for module in "${EXPECTED_MODULES[@]}"; do
    [[ "$module" == anysdui-compose-markdown ]] && continue
    for publication in "$module" "${KMP_SUFFIXES[@]/#/$module-}"; do
      [[ -f "$repo/dev/fediim/$publication/$version/$publication-$version.pom" ]] || continue
      check_no_dependency_artifact "$repo/dev/fediim/$publication/$version/$publication-$version.pom" 'markdown(-[a-z0-9-]+)?' || exit 1
      check_no_module_artifact "$repo/dev/fediim/$publication/$version/$publication-$version.module" 'markdown(-[a-z0-9-]+)?' || exit 1
    done
  done
  check_dependency_scope "$repo/dev/fediim/anysdui-compose-markdown-jvm/$version/anysdui-compose-markdown-jvm-$version.pom" markdown runtime || exit 1
  echo "OK: only anysdui-compose-markdown lists org.jetbrains:markdown, at runtime scope"

  # The shared image loader loads Markdown images (#1642, Human gate 2): markdown depends on basic at runtime scope.
  check_dependency_scope "$repo/dev/fediim/anysdui-compose-markdown-jvm/$version/anysdui-compose-markdown-jvm-$version.pom" anysdui-compose-basic runtime || exit 1
  echo "OK: anysdui-compose-markdown lists anysdui-compose-basic at runtime scope"
}

# A consumer that has not opted in cannot call a declaration AnySDUI's modules share (RFC-0009 §6): the smoke
# build's optInNegative compilation must fail with one error, the opt-in one, on UnoptedCall.kt.
check_opt_in_negative() {
  local repo="$1" version="$2" out errors
  if out="$(./gradlew -p contract/publishing-smoke compileOptInNegativeKotlinJvm \
    "-Dmaven.repo.local=$repo" "-PanysduiVersion=$version" --console=plain 2>&1)"; then
    fail "contract/publishing-smoke: UnoptedCall.kt compiled; a marked declaration is callable without opting in"
  fi
  errors="$(grep '^e: ' <<<"$out" || true)"
  if [[ "$(grep -c . <<<"$errors")" != 1 || "$errors" != *"/UnoptedCall.kt:"* ||
    "$errors" != *"shared between AnySDUI's own modules"* ]]; then
    echo "$out" >&2
    fail "contract/publishing-smoke: optInNegative failed for another reason than the opt-in requirement"
  fi
  echo "OK: a consumer that has not opted in cannot call a marked declaration (${errors##*/})"
}

# The snapshot collections of SurfaceHost and SurfaceState are read-only to a consumer (#1738): the smoke build's
# readOnlyNegative compilation must fail with exactly four errors, one per write line of ReadOnlyWrites.kt.
# Counts errors and distinct lines, never message text: K2 words each kind of write differently.
check_read_only_negative() {
  local repo="$1" version="$2" out errors lines
  if out="$(./gradlew -p contract/publishing-smoke compileReadOnlyNegativeKotlinJvm \
    "-Dmaven.repo.local=$repo" "-PanysduiVersion=$version" --console=plain 2>&1)"; then
    fail "contract/publishing-smoke: ReadOnlyWrites.kt compiled; a snapshot collection or the host is writable by a consumer"
  fi
  errors="$(grep '^e: ' <<<"$out" || true)"
  lines="$(sed -n 's|^e: .*/ReadOnlyWrites\.kt:\([0-9][0-9]*\):.*|\1|p' <<<"$errors" | sort -u | grep -c . || true)"
  if [[ "$(grep -c . <<<"$errors")" != 4 || "$lines" != 4 ]]; then
    echo "$out" >&2
    fail "contract/publishing-smoke: readOnlyNegative must fail with 4 errors on 4 lines of ReadOnlyWrites.kt, one per write"
  fi
  echo "OK: a consumer cannot write surfaces, emittedErrors, components or host (4 errors, one per write)"
}

# An Android-only consumer (#1284): a wrapper module over a foreign-package design system, compiled
# for its debug variant with no srcDir or dependsOn wiring. Extra arguments go to Gradle.
android_smoke() {
  local build=contract/android-smoke/sdui/build.gradle.kts out=contract/android-smoke/sdui/build/generated/ksp/debug
  if grep -Eq 'srcDir|dependsOn' "$build"; then
    fail "$build wires generated sources by hand (srcDir/dependsOn); AGP picks the KSP output up itself"
  fi
  if [[ -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" ]]; then
    local sdk
    sdk="$(sed -n 's/^sdk\.dir=//p' "$REPO_ROOT/local.properties" 2> /dev/null || true)"
    [[ -n "$sdk" ]] || fail "set ANDROID_HOME, or sdk.dir in $REPO_ROOT/local.properties, for contract/android-smoke"
    export ANDROID_HOME="$sdk"
  fi
  ./gradlew -p contract/android-smoke "$@" :sdui:compileDebugKotlin --console=plain
  grep -q '"AcmeButton"' "$out/resources/catalog.json" || fail "contract/android-smoke: catalog.json has no AcmeButton component"
  ! grep -q 'AcmeButtonSdui' "$out/resources/catalog.json" || fail "contract/android-smoke: catalog.json names the wrapper function"
  [[ -f "$out/kotlin/com/acme/sdui/anysdui/generated/SduiRenderer.kt" ]] || fail "contract/android-smoke: SduiRenderer.kt was not generated under $out"
  echo "OK: contract/android-smoke compiles its debug variant: a renamed component over a foreign enum, no srcDir/dependsOn"
}

case "$MODE" in
  --remote)
    [[ -n "${ORG_GRADLE_PROJECT_GitHubPackagesUsername:-}" && -n "${ORG_GRADLE_PROJECT_GitHubPackagesPassword:-}" ]] ||
      fail "set ORG_GRADLE_PROJECT_GitHubPackagesUsername and ORG_GRADLE_PROJECT_GitHubPackagesPassword (a token with read:packages)"
    # An empty maven.repo.local plus the smoke build's exclusiveContent means nothing can resolve from mavenLocal.
    ./gradlew -p contract/publishing-smoke clean compileKotlinJvm compileKotlinJs \
      "-Dmaven.repo.local=$TMP/empty-m2" "-PanysduiVersion=$MODE_ARG" -PanysduiRepository=githubPackages \
      --refresh-dependencies --console=plain
    echo "OK: contract/publishing-smoke compiles against dev.fediim $MODE_ARG from GitHub Packages"
    android_smoke clean "-Dmaven.repo.local=$TMP/empty-m2" "-PanysduiVersion=$MODE_ARG" -PanysduiRepository=githubPackages \
      --refresh-dependencies
    ;;

  default)
    check_abi_dumps "$REPO_ROOT" || exit 1
    echo "OK: ABI reference dumps complete across ${#EXPECTED_MODULES[@]} modules (anysdui-bom excluded)"
    publish "$TMP/m2"
    check_module_set "$TMP/m2"
    check_publications "$TMP/m2" "$VERSION_NAME"
    ./gradlew -p contract/publishing-smoke compileKotlinJvm compileKotlinJs compileCatalogOnlyKotlinJvm \
      "-Dmaven.repo.local=$TMP/m2" "-PanysduiVersion=$VERSION_NAME" --console=plain
    echo "OK: contract/publishing-smoke compiles against the published artifacts"
    check_opt_in_negative "$TMP/m2" "$VERSION_NAME"
    check_read_only_negative "$TMP/m2" "$VERSION_NAME"
    android_smoke "-Dmaven.repo.local=$TMP/m2" "-PanysduiVersion=$VERSION_NAME"
    ;;

  --unsigned-release)
    publish "$TMP/m2" "-PVERSION_NAME=$VERIFY_VERSION"
    check_module_set "$TMP/m2"
    check_publications "$TMP/m2" "$VERIFY_VERSION"
    [[ -z "$(find "$TMP/m2" -name '*.asc')" ]] || fail "signatures were produced without opting in"
    echo "OK: a non-SNAPSHOT version publishes without a signing key and is unsigned"
    ;;

  --signed)
    if ! command -v gpg > /dev/null; then
      echo "SKIP: gpg not installed"
      exit 0
    fi
    export GNUPGHOME="$TMP/gnupg"
    mkdir -m 700 "$GNUPGHOME"
    gpg --batch --pinentry-mode loopback --passphrase '' \
      --quick-gen-key "AnySDUI publication verify <verify@example.invalid>" rsa3072 sign 1d 2> /dev/null
    # A throwaway key that lives only in $TMP; it is never printed and is deleted on exit.
    ORG_GRADLE_PROJECT_signingInMemoryKey="$(gpg --batch --pinentry-mode loopback --passphrase '' --armor --export-secret-keys)"
    export ORG_GRADLE_PROJECT_signingInMemoryKey
    export ORG_GRADLE_PROJECT_signAllPublications=true

    publish "$TMP/m2" "-PVERSION_NAME=$VERIFY_VERSION"
    check_module_set "$TMP/m2"
    check_publications "$TMP/m2" "$VERIFY_VERSION"
    unsigned="$(artifact_files "$TMP/m2/dev/fediim" | while IFS= read -r file; do
      [[ -f "$file.asc" ]] || echo "$file"
    done)"
    [[ -z "$unsigned" ]] || fail "artifacts without a signature:"$'\n'"$unsigned"
    echo "OK: every published artifact is signed"
    ;;
esac
