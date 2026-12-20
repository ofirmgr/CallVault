# Personal CallVault build

Personal fork of [madkongo/CallVault](https://github.com/madkongo/CallVault): the latest upstream release plus a small
patch stack, signed with my own key and published as a Release here. Not affiliated with upstream; report bugs there.

## Branches

| Branch | Content |
|---|---|
| `pipeline` (default) | This README, the workflow and its scripts. No app code. |
| `patched` | Upstream release tag + my patch commits. Never rebased by CI; CI rebuilds the stack in each run. |
| `main` | Upstream's `main` as forked. Not used by the pipeline. |

## Patch commits

Every commit on `patched` above its upstream tag has trailers:

```
Patch: hyperos-mode-owner
Patch-Role: test            # or: fix
Patch-Test: *HyperOsModeOwnerTest*   # test commits only: the Gradle --tests filter
```

A patch is a **test** commit that fails on upstream (reproduces the bug) and a **fix** commit that makes it pass.

| Patch | Upstream issue | Why |
|---|---|---|
| `hyperos-mode-owner` | [#101](https://github.com/madkongo/CallVault/issues/101) | HyperOS prints no `mAudioModeOwner`, so switched-off apps were recorded |
| `sticky-excluded-skip` | none (personal behavior) | Once an excluded app's call is skipped, a skip-watch read reverses it only on evidence of another app (ChatGPT drops its capture before its player at hang-up). Logic in `StickyExcludedSkip.kt`; upstream files carry three `// patch: sticky-excluded-skip` hook lines |
| `early-excluded-hold` | none (personal behavior) | When the first read sees no capture or player yet but an excluded app owns the call mode (ChatGPT, 2026-12-20), the start holds and re-reads instead of recording at once; two CONFIRMED reads skip, any other app's audio records. Logic in `EarlyModeOwner.kt` (recorder) and `EarlyExcludedHold.kt` (app); upstream files carry `// patch: early-excluded-hold` hook lines |

## What the workflow does (daily, or Actions → Patched release → Run)

1. Takes upstream's latest release tag. If `<tag>-ofir.<patched sha>` is already released, stops.
2. For each patch: applies only its test commit to pure upstream and runs it. **Passes → upstream fixed it**: the fix
   is left out of the build and an issue "Patch no longer needed" is opened here.
3. Replays the remaining commits on the tag (commits already in upstream are dropped), runs all patch tests.
4. Builds `assembleRelease`, signs it with the key in the repo secrets, publishes Release `<tag>-ofir.<sha>`.
5. On a conflict or a failing patch test: no release, an issue "Patch stack needs attention" is opened.

## Fixing a conflict by hand

```sh
git fetch upstream --tags
git checkout patched
git rebase <new-upstream-tag>     # resolve, keep the trailers
./gradlew :app:testDebugUnitTest --tests '<Patch-Test filter>'
git push --force-with-lease origin patched
gh workflow run patched-release.yml --ref pipeline
```

## Signing

Secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (consumed by upstream's `ci-release`
signing config). The keystore is shared by all my personal app builds; its backup and password live outside GitHub.
A build signed with this key cannot update the upstream-signed app: switching requires one uninstall.

## Install

[Obtainium](https://github.com/ImranR98/Obtainium): add this repository's URL as a GitHub source.
