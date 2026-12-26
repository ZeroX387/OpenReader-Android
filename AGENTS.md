# OpenReader — repository guidance for coding agents

Before changing code, read:

1. `PROJECT_CONTEXT.md`
2. `CURRENT_STATE.md`
3. `DECISIONS.md`
4. `ROADMAP.md`
5. `AI_TASKS.md`
6. `docs/BUILD_631_REGRESSION_SPEC.md`

The active work is the #631 regression fix on `fix/reader-formats-regression-631`. The last verified source revision as of 2026-12-26 is `0f39054cd4ffd1eebf146ea32a527a4569ae082e` (CI #665). This is a checkpoint, not a pinned requirement to discard later work. Check branch, status, history and existing changes first; never overwrite local work or start again from main without a reason.

- Preserve `com.openreader`, permanent signing key, compatible updates, original book files and existing features.
- Diagnose before changing code. Keep fixes focused and avoid arbitrary layout/margin changes.
- Separate binary DOC from DOCX and reflow formats from fixed-page PDF.
- Use tests and CI to verify the exact changed revision. Report device/file tests separately; do not claim them when unavailable.
- Do not commit credentials, private book files or unredacted logs.
- Do not push implementation directly to main or merge without owner approval.
- Keep project docs current with verified facts, open issues and links to test/build evidence.
