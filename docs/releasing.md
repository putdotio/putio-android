# Releasing

## Full checks

Every Play upload first needs the [full checks](../.github/workflows/full-checks.yml)
to pass on its exact commit. The [delivery gate](../.github/workflows/delivery-ref.yml)
reuses a recorded pass or runs them itself. If they fail, nothing is uploaded.
Fix `main`; the next delivery checks the new commit.

## Play delivery recovery

Only the repository owner dispatches Play workflows. **Never repeat an
upload while the commit outcome is unknown.**

1. Make sure the interrupted workflow has stopped. Run
   [Play Recovery](../.github/workflows/play-recovery.yml) on `main` with `inspect`.
2. Compare the mobile and TV version codes, track and release status with
   Play Console. If the outcome is unclear, leave the checkpoint intact.
3. Choose the [recovery operation](../build-logic/src/main/kotlin/OwnerTask.kt)
   below. For each change, copy the exact digest from the latest `inspect`
   into `revision`. Check `confirmed` only after the writer has stopped,
   you've reconciled both bundles and you've verified the requested outcome
   in Play. Leave unlisted inputs blank.

| Situation                                                                 | Operation           | Additional input                                                            |
| ------------------------------------------------------------------------- | ------------------- | --------------------------------------------------------------------------- |
| Play committed both bundles, but the workflow stopped before verification | `confirm-delivery`  | None. The workflow uses the pending receipt.                                |
| The checkpoint has a receipt, but Play never committed                    | `abandon-upload`    | `tv_code`: pending upload's TV version code. The reserved codes stay spent. |
| A promotion stopped midway and you've reconciled the production track     | `finish-inspection` | `run`: exact `writer` value from `inspect` (run ID and attempt).            |
| An interrupted promotion reached production                               | `confirm-release`   | `tv_code`: active candidate's TV version code.                              |
| The candidate will never ship                                             | `cancel-candidate`  | `tv_code`: active candidate's TV version code.                              |

If `inspect` shows a `writer`, complete `finish-inspection` before confirming
or cancelling the candidate. Run `inspect` again for the new `revision`.

An upload that stopped before recording a receipt needs no recovery. The next delivery
replaces it, and its version codes stay spent.

[Play Release](../.github/workflows/play-release.yml) and
[weekly submissions](../.github/workflows/play-weekly.yml) roll out to everyone
after approval. If Play rejects a submission, fix the cause on `main` and
check the next submission in Play Console.
