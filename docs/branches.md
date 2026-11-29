# Branches

The repository keeps three long-lived branches. Everything else is removed once its
changes have reached `working-builds`.

| Branch | Purpose | Who writes it |
|---|---|---|
| `main` | Always the commit of the latest release tag | Only [`main-from-tag.yml`](../.github/workflows/main-from-tag.yml), on tag push |
| `working-builds` | Release branch; every change lands here first | Pull requests and direct pushes |
| `nightly` | Rolling copy of every change; always the tip of `working-builds` | Only [`nightly.yml`](../.github/workflows/nightly.yml) |

## Flow

1. Work goes to `working-builds` (through a pull request; `pluvia-pr-check.yml` runs
   there). Nothing is pushed to `main` or `nightly` by hand.
2. Every push to `working-builds` fast-forwards `nightly` to the same commit, so
   `nightly` always carries all changes.
3. A release is a `v*` tag on a commit from `working-builds` (see
   [Updates and releases](../README.md#updates-and-releases)). Pushing the tag builds
   the signed APK and, in the same run, points `main` at the tagged commit.

## Notes

- `main` is force-updated because tags are cut from `working-builds`, whose history is
  not always linear. Branch protection on `main` must allow force pushes from the
  workflow, or the `main-from-tag.yml` run fails without changing anything.
- `nightly` is fast-forward only. If a commit lands on `nightly` directly, the mirror
  run leaves `nightly` untouched and reports it instead of overwriting the commit.
- Tagged builds are reproduced from the tag, never from a branch tip.
