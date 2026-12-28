# Feedback on #669

Changes are for review against PR #5, not part of signed #669.

- EPUB: in synthetic XHTML a bare nonbreaking space between two paragraphs
  generated a blank line. Keep explicit spacer paragraphs and inline NBSP.
  A 760 kB valid chapter previously lost list and quote blocks and its hyperlink.
  Preserve the normal parser at this size. DOM memory on much larger chapters
  needs device testing. Text changes can invalidate the saved EPUB text signature.
- DOC: reuse the DOCX reader on ZIP input under .doc only after verifying the
  WordprocessingML document and body. Keep RTF and read-only HWPF paths.
  Original failing DOC files and sanitized failure classes are still needed.
- PDF: read and write the same fit preference, use the reading theme for controls,
  reserve separate control slots to avoid changing the transform on toggle.
  This trades some hidden-bar space for stable geometry. Never crop page content.
  Local file URIs avoid a second disk copy. Only provider copies are deleted.
- Pencil: cancel selection with × or Back. Count matches asynchronously only for
  global replacement. Run replacement and file writes off the UI thread.
  Confirm repeated words, changing word lengths, undo, reopening and rotation.
- CI on stacked PRs runs tests and debug assembly without permanent signing.

## Cloud JVM probe

JDK 21, Kotlin 2.1.10, median of five runs after two warmups. Synthetic document:
20,000 lines of "слово тест абзац строка " repeated five times per line, trimmed
at the end. Compare #669 to this branch in separate JVMs. Times in milliseconds.

| Stage | #669 | Candidate |
|---|---:|---:|
| Normalize already canonical text and 20,000 blocks | 13.29 | 6.24 |
| Find intersecting blocks for all 12,000-character chunks | 6.68 | 1.55 |
| Replace first local occurrence without metadata | 34.20 | 3.49 |
| Parse 3,000 XHTML paragraphs with italic runs | 23.15 | 23.28 |
| Parse 27,136-byte SampleDoc.doc | 4.65 | 9.00 |

No parser speedup established. Recheck import on a device. The ranges benchmark
excludes Compose layout. No Android SDK, emulator or original books on this host.
Measure OR.parse, OR.normalize, OR.paginate and time to first visible page on
the same phone and books before making end-to-end performance claims.
