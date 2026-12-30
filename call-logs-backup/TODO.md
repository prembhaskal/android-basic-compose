# TODO — CallArchive

## Sync progress indicator

**Problem:** Tapping **Sync Now** only shows a static `Syncing…` text
(`SettingsScreen.kt`). A full sync (pull every month chunk, then push every
dirty month) can run for a long time with no sign of what is happening or
how far along it is.

**Current state:**

- `SyncStatus.Running` is a bare object — it carries no phase or progress
  (`data/drive/SyncStatus.kt`).
- `DriveSyncManager.sync()` is a black box: it lists remote chunks,
  downloads + decodes + merges each one, then encodes + uploads each dirty
  month, emitting nothing until it finishes or fails.

**Idea:**

- Extend `SyncStatus.Running` to carry a phase + counts, e.g.
  `Running(phase = Downloading, done = 3, total = 40)` with phases
  `Listing`, `Downloading`, `Merging`(?), `Backing up` / `Uploading`.
- Emit progress from `DriveSyncManager.sync()` as each chunk is
  downloaded/merged and each month is uploaded (total is known after
  `api.list(...)` and after `dao.dirtyMonths()`).
- In Settings (and ideally a banner on Home, since `SyncWorker` runs the
  same manager in the background), show the phase text plus a
  `LinearProgressIndicator`: determinate when the total is known,
  indeterminate while listing/decoding.

**Acceptance:**

- [ ] During Sync Now, the user sees the current phase, e.g.
      "Backing up… 2 of 5 months", updating as months complete.
- [ ] A failed upload/download shows which phase/month failed.
- [ ] Unit test: progress states are emitted in order for a multi-chunk sync.

**Refs:** `data/drive/DriveSyncManager.kt`, `data/drive/SyncStatus.kt`,
`ui/settings/SettingsScreen.kt`, `work/SyncWorker.kt`
