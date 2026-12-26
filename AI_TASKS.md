# OpenReader — AI Task Handoff

Last updated: 2026-12-26

## Start here (Codex)

Continue the existing project. Do not recreate it or restart the regression fixes from scratch.

- Repository: https://github.com/ZeroX387/OpenReader-Android
- Implementation branch: `fix/reader-formats-regression-631`.
- Last verified source revision: `0f39054cd4ffd1eebf146ea32a527a4569ae082e`.
- Candidate: [#665](https://github.com/ZeroX387/OpenReader-Android/actions/runs/50322617194) (successful JVM tests, signed APK, artifact). #666 belongs to main and does not contain the regression branch's changes.
- Read `PROJECT_CONTEXT.md`, `CURRENT_STATE.md`, `DECISIONS.md`, `ROADMAP.md`, and `docs/BUILD_631_REGRESSION_SPEC.md` before editing. If the documentation PR has not yet been merged into the regression branch, read the docs on `docs/631-codex-handoff` without replacing the implementation checkout.

## Active handoff

### Reader review on `fix/reader-pagination-and-controls-631`

- The [code and tests](https://github.com/ZeroX387/OpenReader-Android/commit/c3f0da553a5aba8f653789a574c6618c03626a9b) start from `9574ae6` on the regression branch and retain its DOC diagnostics, EPUB position checks, XML decoding and PDF fit modes.
- Changes cover text pagination, typography, the correction menu, search and contents, RTF import, EPUB handling, PDF navigation and zoom. See [current state](CURRENT_STATE.md) and the [test matrix](docs/FORMAT_REGRESSION_MATRIX.md) for the local build, emulator checks and remaining acceptance work.

### Earlier handoff

The accepted scope is the five tasks in the #631 regression specification. Code for several fixes is already present; real-file verification remains open. The legacy DOC parser is the most clearly unfinished implementation task.

1. Check local branch, status, upstream and recent commits; fetch remote information without overwriting local changes.
2. Identify the exact source revision and existing fixes; verify that the checked-out branch contains the #665 changes. Do not accidentally start from main.
3. Reproduce the reports using the original samples and sanitized Logcat. If samples/device are unavailable, distinguish synthetic test coverage from physical-device acceptance and request the missing evidence rather than guess.
4. Investigate legacy binary DOC independently of DOCX, including failure mode and loading time. Implement only a demonstrated fix.
5. Verify the shared text viewport on TXT/DOC/DOCX and EPUB/FB2, EPUB order and position, MOBI/AZW3 import and PDF controls/geometry using the format-specific acceptance matrix.
6. Make small focused changes, preserve existing features, and run tests after each relevant change. The workflow currently runs `gradle testDebugUnitTest` and `gradle assembleDebug` on JDK 17; use the repository's available Gradle setup locally.
7. Record results with exact commit, CI link, tested input characteristics and device/Android version. Never claim real-device or file validation unless actually performed.
8. Keep changes in a task-specific branch of the regression work if another assistant is active. Open a PR for review. Do not merge into main without owner approval.

## Roles

- Owner: sets priorities, supplies relevant sample files, tests on a real device and approves merges.
- Codex: inspects the code, implements agreed fixes, runs tests and documents results.
- ChatGPT / other assistants: scope, review, documentation or separately assigned tasks. No concurrent edits to the same branch.

## Report template

- Task / branch / commit / PR:
- Repro (file format, size, device, steps, sanitized logs):
- Root cause (or remaining uncertainty):
- Changed files and behavior:
- Tests actually run and results (CI link):
- Device-tested scenarios:
- Not verified / limitations / next step:
- Documentation updated:
