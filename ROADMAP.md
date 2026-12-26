# OpenReader — Roadmap

Last updated: 2026-12-26. Priorities can be changed by the project owner.

**Current priority: finish the #631 regression tasks on `fix/reader-formats-regression-631`.** See `CURRENT_STATE.md` and `docs/BUILD_631_REGRESSION_SPEC.md`. Avoid new features before the existing core works reliably.

## Priority 0 — Establish a reliable baseline

- [x] Verify source candidate [#665](https://github.com/ZeroX387/OpenReader-Android/actions/runs/50322617194): regression branch, JVM tests and signed APK. Main build #666 is not the candidate.
- [ ] Install it on a physical Android device.
- [ ] Create a repeatable test set for each intended file format.
- [ ] Record device model, Android version, file size, page count, loading time and result.
- [ ] Verify full-screen reading and system-bar restoration.

## Priority 1 — Stabilize book opening and rendering

- [ ] Reproduce failing/slow legacy DOC opening; investigate binary DOC parser independently of DOCX.
- [ ] Retest FB2 and MOBI crashes with the original samples, and PDF fixed-page rendering/controls.
- [ ] Inspect parsing and loading paths for large files; avoid blocking the UI thread.
- [ ] Add clear loading, progress and error states where needed.
- [ ] Investigate memory use and safe handling of large documents.
- [ ] Retest TXT/DOC/DOCX viewport bounds; EPUB order, initial/restored position and spacing; FB2 formatting and chapter navigation.
- [ ] Do not mark a format as supported until it passes a documented test.

## Priority 2 — Protect core reading experience

- [ ] Verify reading position persistence across app restarts.
- [ ] Verify font size, margins, line spacing and themes.
- [ ] Verify library metadata, favorites, sorting and collections.
- [ ] Improve error messages for unsupported, encrypted, scanned or malformed files.
- [ ] Add regression tests for fixes where practical.

## Priority 3 — Complete reader functionality

- [ ] Table of contents and chapter navigation.
- [ ] In-book text search.
- [ ] Bookmarks, highlights, notes and quotes.
- [ ] Reading statistics and progress display.
- [ ] Cover and metadata handling improvements.

## Priority 4 — Reliability and release readiness

- [ ] Manual and automatic local backup/restore.
- [ ] Review permissions and URI persistence for imported/shared files.
- [ ] Accessibility, localization and UI polish.
- [ ] Verify signed APK upgrade path between releases.
- [ ] Prepare release notes and a reproducible release checklist.

## Working rule

Fix and verify existing core behavior before adding new features. Keep each task small enough to review and test independently.
