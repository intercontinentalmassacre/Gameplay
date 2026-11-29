# Branches

Three long-lived branches, each with one job.

| Branch | Purpose | Who writes it |
|---|---|---|
| `nightly` | Default branch. All development lands here | Every pull request and push |
| `working-builds` | Hardware-verified work; releases are tagged here | Pull requests from `nightly` for changes that run on real devices |
| `main` | The latest published release plus its generated changelog entry | Only [`main-from-tag.yml`](../.github/workflows/main-from-tag.yml) |

## Flow

1. Work goes to `nightly` (pull requests or direct pushes).
   [`pluvia-pr-check.yml`](../.github/workflows/pluvia-pr-check.yml) runs the build
   checks there.
2. A change that runs on hardware is pulled into `working-builds` with a pull request
   from `nightly`. Nothing reaches `working-builds` without that verification.
3. A release is a `v*` tag on a commit from `working-builds` (see
   [Updates and releases](../README.md#updates-and-releases)). Two workflows run:
   - `release.yml` builds and publishes the signed APK;
   - `main-from-tag.yml` moves `main` to the tagged commit and prepends a changelog
     entry for everything since the previous tag.

`main` and `working-builds` are never written by hand; `nightly` is the only branch
where ordinary commits land.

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

- Repository settings must have `nightly` as the default branch so pull requests and
  fresh clones target it. This is a GitHub setting, not a file in the repository.
- `main` is force-updated because tags are cut from `working-builds`, whose history is
  not always linear. The workflow moves a local `main` branch, so it pushes a commit;
  pushing the tag object itself (`git push origin refs/tags/v0.7:refs/heads/main`) is
  rejected by GitHub because an annotated tag is not a commit ref. Use
  `git push --force origin v0.7^{commit}:refs/heads/main` or the commit id.
- If the remote refuses the update, the run pushes a `release/<tag>` branch and opens a
  pull request with the generated changelog.
- Tagged builds are reproduced from the tag, never from a branch tip.
