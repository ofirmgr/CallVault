#!/usr/bin/env bash
# Rebuild the personal patch stack on the latest upstream release.
#
# Run inside a clone of this fork (cwd), with remote `upstream` fetched (tags) and `origin/patched` fetched.
# The patch stack is every commit on origin/patched that is not in its upstream base. Each commit carries trailers:
#   Patch: <name>              which patch it belongs to
#   Patch-Role: test | fix     a test commit reproduces the bug; a fix commit makes the test pass
#   Patch-Test: <gradle filter> (test commits) the --tests filter that runs that patch's tests
#
# Outputs (to $GITHUB_OUTPUT when set): upstream_tag, release_tag, skip, dropped, applied.
# Exit codes: 0 = built tree ready in the working copy (or skip=true), 2 = needs a human (conflict / failing test).
set -euo pipefail

UPSTREAM_REPO="${UPSTREAM_REPO:?}"
FORK_REPO="${FORK_REPO:?}"
GRADLE_TEST="${GRADLE_TEST:-./gradlew --no-daemon --console=plain :app:testDebugUnitTest}"
out() { echo "$1=$2"; [ -n "${GITHUB_OUTPUT:-}" ] && echo "$1=$2" >> "$GITHUB_OUTPUT"; return 0; }
trailer() { git log -1 --format=%B "$1" | git interpret-trailers --parse | sed -n "s/^$2: //p" | head -1; }
submodules() { [ "${SUBMODULES:-true}" = "true" ] && git submodule update --init --recursive -q; return 0; }
checkout_clean() { git checkout -q --detach "$1"; submodules; }

NEW_TAG="${FORCE_UPSTREAM_TAG:-$(gh api "repos/$UPSTREAM_REPO/releases/latest" --jq .tag_name)}"
PATCHED_SHA="$(git rev-parse origin/patched)"
RELEASE_TAG="${NEW_TAG}-ofir.$(git rev-parse --short=8 "$PATCHED_SHA")"
out upstream_tag "$NEW_TAG"
out release_tag "$RELEASE_TAG"

if [ "${FORCE:-false}" != "true" ] && gh release view "$RELEASE_TAG" --repo "$FORK_REPO" >/dev/null 2>&1; then
  echo "Release $RELEASE_TAG already exists: nothing new upstream or in the patch stack."
  out skip true
  exit 0
fi
out skip false

# The stack's base is the newest upstream tag it contains.
BASE_TAG="$(git describe --tags --abbrev=0 --match 'v*' "$PATCHED_SHA")"
mapfile -t COMMITS < <(git rev-list --reverse "$BASE_TAG..$PATCHED_SHA")
echo "Base $BASE_TAG -> $NEW_TAG, ${#COMMITS[@]} patch commit(s)"

# 1. Which patches did upstream fix? Apply only the patch's TEST commit(s) to pure upstream and run them.
declare -A REDUNDANT=()
mapfile -t PATCHES < <(for c in "${COMMITS[@]}"; do trailer "$c" Patch; done | awk 'NF && !seen[$0]++')
for p in "${PATCHES[@]}"; do
  tests=(); filter=""
  for c in "${COMMITS[@]}"; do
    if [ "$(trailer "$c" Patch)" = "$p" ] && [ "$(trailer "$c" Patch-Role)" = "test" ]; then
      tests+=("$c"); filter="$(trailer "$c" Patch-Test)"
    fi
  done
  if [ ${#tests[@]} -eq 0 ] || [ -z "$filter" ]; then echo "[$p] no test commit: cannot tell if upstream fixed it; keeping it"; continue; fi
  checkout_clean "$NEW_TAG"
  if ! git cherry-pick --empty=drop "${tests[@]}" >/dev/null 2>&1; then
    git cherry-pick --abort 2>/dev/null || true
    echo "[$p] test does not apply to $NEW_TAG: unknown; keeping the fix"; continue
  fi
  if $GRADLE_TEST --tests "$filter" > "/tmp/redundancy-$p.log" 2>&1; then
    echo "[$p] its test PASSES on pure $NEW_TAG: upstream fixed it, dropping the fix"
    REDUNDANT[$p]=1
  else
    echo "[$p] its test fails on pure $NEW_TAG: the fix is still needed"
  fi
done

# 2. Replay the stack on the new tag, without the fixes upstream made redundant.
checkout_clean "$NEW_TAG"
applied=(); dropped=(); filters=()
for c in "${COMMITS[@]}"; do
  p="$(trailer "$c" Patch)"; role="$(trailer "$c" Patch-Role)"; subj="$(git log -1 --format=%s "$c")"
  if [ -n "$p" ] && [ -n "${REDUNDANT[$p]:-}" ] && [ "$role" = "fix" ]; then dropped+=("$p: $subj"); continue; fi
  before="$(git rev-parse HEAD)"
  if ! git cherry-pick --empty=drop "$c" >/dev/null 2>&1; then
    git cherry-pick --abort 2>/dev/null || true
    echo "CONFLICT: '$subj' ($c) does not apply on $NEW_TAG"
    out conflict "$subj"
    exit 2
  fi
  [ "$(git rev-parse HEAD)" != "$before" ] || { dropped+=("$p: $subj (already in upstream)"); continue; }
  applied+=("$subj")
  [ "$role" = "test" ] && filters+=("--tests" "$(trailer "$c" Patch-Test)")
done
submodules

# 3. Every patch test must pass on the result.
if [ ${#filters[@]} -gt 0 ] && ! $GRADLE_TEST "${filters[@]}"; then
  echo "Patch tests FAIL on the rebuilt stack"
  out test_failure true
  exit 2
fi

join() { local IFS='|'; echo "$*"; }
out applied "$(join "${applied[@]}")"
out dropped "$(join "${dropped[@]}")"
out built_sha "$(git rev-parse HEAD)"
echo "Ready: ${#applied[@]} applied, ${#dropped[@]} dropped"
