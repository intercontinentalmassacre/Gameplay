# Branches

The repository keeps three long-lived branches. Everything else is removed once its
changes have reached `working-builds`.

| Branch | Purpose | Who writes it |
|---|---|---|
| `main` | The latest published release, plus the generated changelog entry for it | Only [`main-from-tag.yml`](../.github/workflows/main-from-tag.yml) |
| `working-builds` | Release branch; every change lands here first | Pull requests and direct pushes |
| `nightly` | Rolling copy of every change; always the tip of `working-builds` | Only [`nightly.yml`](../.github/workflows/nightly.yml) |

## Flow

1. Work goes to `working-builds` through a pull request; `pluvia-pr-check.yml` runs
   there. Nothing is pushed to `main` or `nightly` by hand.
2. Every push to `working-builds` fast-forwards `nightly` to the same commit, so
   `nightly` always carries all changes.
3. A release starts with a `v*` tag on a commit from `working-builds` (see
   [Updates and releases](../README.md#updates-and-releases)). Two workflows run:
   - `release.yml` builds and publishes the signed APK;
   - `main-from-tag.yml` moves `main` to the tagged commit and prepends a changelog
     entry for everything since the previous tag.

## Release changelog

`main-from-tag.yml` writes `## <version> — <date>` into `CHANGELOG.md` with one bullet
per non-merge commit between the previous tag and the new one, then keeps every older
entry below it. The entry is committed on `main` together with the release, so the
published branch always explains what shipped.

If the tagged commit already carries a `## <version>` section (the curated release
notes prepared before tagging), the workflow keeps it and only moves `main`, so
hand-written notes are never duplicated or replaced.

The generated list is a starting point: the curated wording, grouping and omissions of
a release are edited by hand in `CHANGELOG.md` when the tag is prepared. Generate the
entry locally the same way if you publish a tag from a fork:

```sh
previous=$(git describe --tags --abbrev=0 "$TAG^")
git log --no-merges --reverse --pretty='- %s' "$previous..$TAG"
```

## Notes

- `main` is force-updated because tags are cut from `working-builds`, whose history is
  not always linear. The workflow moves a local `main` branch, so it pushes a commit;
  pushing the tag object itself (`git push origin refs/tags/v0.7:refs/heads/main`) is
  rejected by GitHub because an annotated tag is not a commit ref. Use
  `git push --force origin v0.7^{commit}:refs/heads/main` or the commit id.
- If the remote refuses the update, the run pushes a `release/<tag>` branch and opens a
  pull request with the generated changelog.
- `nightly` is fast-forward only. If a commit lands on `nightly` directly, the mirror
  run leaves `nightly` untouched and reports it instead of overwriting the commit.
- Tagged builds are reproduced from the tag, never from a branch tip.
