# OpenReader — repository guidance for coding agents

Before changing code, read:

1. `PROJECT_CONTEXT.md`
2. `CURRENT_STATE.md`
3. `DECISIONS.md`
4. `ROADMAP.md`
5. `AI_TASKS.md`
6. `docs/BUILD_631_REGRESSION_SPEC.md`

The verified release candidate is #682 (0.4.20-rc3, versionCode 782), PR #14 on `release/audit-679`, source `9bba266347ed27aa726593e9e44e57986ee6254a`. See [release gates](docs/RELEASE_682_RU.md). Earlier #631 notes are historical. Check branch, status, history and existing changes first. Do not claim physical acceptance without the owner's test results.

- Preserve `com.openreader`, permanent signing key, compatible updates, original book files and existing features.
- Diagnose before changing code. Keep fixes focused and avoid arbitrary layout/margin changes.
- Separate binary DOC from DOCX and reflow formats from fixed-page PDF.
- Use tests and CI to verify the exact changed revision. Report device/file tests separately; do not claim them when unavailable.
- Do not commit credentials, private book files or unredacted logs.
- Do not push implementation directly to main or merge without owner approval.
- Keep project docs current with verified facts, open issues and links to test/build evidence.
