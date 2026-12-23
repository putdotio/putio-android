# Releasing

## Play delivery recovery

Only the repository owner dispatches Play workflows. **Never repeat an
upload while the commit outcome is unknown.**

1. Make sure the interrupted workflow has stopped. Run
   [Play Recovery](../.github/workflows/play-recovery.yml) on `main` with `inspect`.
2. Compare the mobile and TV version codes, track and release status with
   Play Console. If the outcome is unclear, leave the checkpoint intact.
3. Choose the [recovery operation](../build-logic/src/main/kotlin/OwnerTask.kt)
   below. Use the latest digest from `inspect` for each change.

| Situation                                                                 | Action                                                     |
| ------------------------------------------------------------------------- | ---------------------------------------------------------- |
| Play committed both bundles, but the workflow stopped before verification | Run `confirm-delivery`.                                    |
| The checkpoint has a receipt, but Play never committed                    | Run `abandon-upload`. The reserved codes stay spent.       |
| A promotion stopped midway                                                | Reconcile the production track before `finish-inspection`. |
| An interrupted promotion reached production                               | Run `confirm-release`.                                     |
| The candidate will never ship                                             | Run `cancel-candidate`.                                    |

An upload that stopped before its commit needs no recovery. The next delivery
replaces it, and its version codes stay spent.

[Play Release](../.github/workflows/play-release.yml) and
[weekly submissions](../.github/workflows/play-weekly.yml) roll out to everyone
after approval. If Play rejects a submission, fix the cause on `main` and
check the next submission in Play Console.
