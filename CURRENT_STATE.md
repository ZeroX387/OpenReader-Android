# OpenLekt — Current State

Last checked: 2026-12-30
Repository: https://github.com/ZeroX387/OpenReader-Android

## RC17 · OpenLekt

Пользовательское название изменено. Идентификатор com.openreader, репозиторий, подпись, формат OpenReader/1 и расширение .orb прежние. Открытие длинных текстов сначала измеряет участок у позиции чтения, затем всю книгу. До завершения расчёта общий счётчик скрыт. Кэш последнего текста проверяет SHA-256 доступного файла до 16 МиБ, повторно применяет правки, исключает документы с ресурсами. Для текстового PDF повторное использование извлечённой прозы допускается лишь после открытия PDF, проверки разрешения на извлечение, отсутствия шифрования и совпадения SHA-256. Старые файлы кэша по URI больше не используются.

Платежи и Boosty отложены до письменного разъяснения RuStore и согласования ссылки владельцем.

## Поддержка проекта

Адрес поддержки OpenLekt.app@yandex.ru. Нажатие открывает редактируемое письмо в почтовом приложении. Пользователь сам решает, отправлять ли его. Адрес и отчёт можно скопировать без почтового приложения.

## RC15 · Редактор

База №693, PR #27. Карандаш открывает выбор одного места или всех совпадений. В диалоге виден исходный фрагмент, крестик отменяет черновик. Массовая замена по умолчанию касается одной книги. Для серии выберите коллекцию по имени. Приоритет у конкретного места, затем у книги, затем у коллекции. Новые участники получают общие правила при открытии. При переносе книги её собственные правила не копируются в новую коллекцию. Старые записи книги и коллекции остаются независимыми, их можно убрать отдельно в истории. Старый формат не содержал сведений, какие записи были скопированы автоматически. Если отличаются только регистром два названия прежней коллекции, старый общий файл закрепляется за первым именем по сортировке. Новые правила различают регистр названий.

Правки применяются к исходному тексту общего движка, включая адаптивный PDF. Они не редактируют оригинал, графические страницы или текст ручного постраничного OCR. Для локальных правил используются координаты в исходном тексте. Перенос прежней позиции возможен при однозначном совпадении. При замене текста обновляются привязки текущей позиции и закладок открытой книги.

## RC14 · PDF с обычной прозой

База №692, PR #26. При открытии из библиотеки и через ACTION_VIEW цифровой PDF с разрешённым извлечением и подходящим текстом проходит в общий экран книги. Перелистывание, оформление, поиск по извлечённому тексту, заметки и позиции работают через общий движок. Чтобы вернуться к листу, нажмите в центре и выберите «Оригинал PDF». Выбор сохраняется в библиотеке. В настройках оригинала «Читать как текст» возвращает книгу к тексту. Номер исходного листа соответствует началу видимой страницы. Закладки по листам и по символам независимы. Перенос PDF через резервную копию по-прежнему использует листы и закладки оригинала.

Определение структуры приблизительное. Обложка доступна в оригинале. Небольшие иллюстрации показываются перед текстом листа. Редкие неоднозначные страницы выводятся изображениями. Для поиска в текстовом слое таких страниц, исходных закладок и точной геометрии откройте оригинал. Отдельные пробелы, колонтитулы и нестандартные символы PDF могут извлекаться неточно. Лимиты автоматического режима — 2000 листов и 2,5 млн символов. Для сканов, сложных и коротких материалов остаётся исходный вид и ручной режим OCR при наличии прав. Обработка локальная, временные иллюстрации хранятся в кэше приложения. Нужна физическая проверка на длинных книгах.

## RC13 · Текстовый PDF и клавиши

База №691, PR #25. При открытии текстового режима используются настройки чтения книги либо общие значения. Кнопки A−/A+ сохраняют размер для данного PDF. Старый общий параметр PDF flow_size больше не переопределяет профиль. Сброс индивидуального оформления доступен на первом экране режима. Управление расположено под текстом. Разбиение по исходным страницам, вертикальная прокрутка и возврат к оригиналу сохраняются. На длинной странице аппаратная кнопка сначала прокручивает текст на 90% высоты окна. Направление и включение общие с читалкой.

Пакетный OCR проверяет текстовый слой одним проходом, пропускает сохранённые страницы и при ошибке разбора возвращается к проверке по страницам. Сравнение на 800 синтетических страницах измеряет только определение слоя, без распознавания. Физические клавиши Faust 7 и качество голосов требуют отдельной проверки.

## RC12 · PDF и выравнивание

База №690. В настройках PDF доступны режим по высоте с горизонтальным перемещением и «Читать как текст». Текстовый слой извлекается по одной странице с проверкой разрешений. На пустом слое OCR запускается отдельно. Выбор текста в оглавлении также позволяет открыть результат OCR в режиме чтения. Строки объединяются только по выбору читателя. Колонки, иллюстрации, таблицы и точную геометрию сверяйте в оригинале. Поиск, оглавление и масштаб доступны после возврата в исходный вид, поиск PDF использует исходный текстовый слой. По команде OCR обрабатываются все страницы без текста с сохранением результата каждой страницы в noBackupFilesDir. Повторная команда пропускает готовые страницы. Выход останавливает задание. Поиск по распознанному слою пока не реализован.

HTML с признаками служебной страницы под расширением DOC получает отдельную диагностику. Для HTML-документов применяется существующий статический импорт без выполнения скриптов.

Для обычного текста уменьшено число случаев принудительного выравнивания влево. Сохраняется защита от чрезмерных пробелов в очень коротких строках. Разметка импортёров и сохранённые позиции не меняются.

## RC11 · крупные документы Word

База №689. Основная часть OOXML читается потоково через временный файл в закрытом кеше приложения с удалением в finally. Лимит распаковки 35 млн байт учитывает также пропускаемые части. Предел текста 5 млн символов сохранён. Для .doc с сигнатурой ZIP остаются проверки пространства имён Word и body. Ошибка размера выводится отдельно. Бинарные DOC и RTF сохраняют свои обработчики.

Индекс оглавления v5 пересчитывается при открытии, не сбрасывая позиции. Одиночная пропущенная глава с краткой заглавной меткой восстанавливается только при соответствии соседним номерам и наличии текста. Регрессии проверяются на синтетических документах. Внешние материалы пользователей в репозиторий не добавляются.

## RC10 · проверка перед бетой

[Изменения относительно №688 и ограничения](docs/RC10_RU.md).

## RC9 · оформление по выбору читателя

[Профили чтения и проверка](docs/PROFILES_687_RU.md) поверх PR №20, 20d1710. Изменения полей и палитры применяются по явной команде, файлы книг не затрагиваются.

## RC8 · полноэкранное чтение

[PR №20](https://github.com/ZeroX387/OpenReader-Android/pull/20) от №686, ba73502. В RC7 отступ выреза применялся ко всей области чтения. Теперь для потоковой страницы действуют только книжные поля 32/32/32/16 dp. Защита от камеры остаётся у элементов управления. В CI на Android 15 сравниваются окно, границы текста, первый глиф и счётчик страниц с кодом №685 на одном синтетическом файле. Снимки владельца в проект не включены. PDF и CBZ сохраняют отдельный режим. Физическая приёмка открыта.

## RC7 · жест и фронтальная камера

[PR №19](https://github.com/ZeroX387/OpenReader-Android/pull/19) поверх №685, 8c0bedd. [Интерактивный лист, зоны вырезов и приёмка](docs/DRAG_685_RU.md). Схема хранения книг не меняется. Физическая приёмка остаётся открытой.

## RC6 · проверка чтения

[PR №18](https://github.com/ZeroX387/OpenReader-Android/pull/18) основан на №684, f9abab0. [Режим меню, перелистывание и системная озвучка](docs/READING_684_RU.md). Уточнение Влада о временном перекрытии краёв заменяет масштабирование RC5. Физическая приёмка открыта.

## Проверка интерфейса RC5

[PR №17](https://github.com/ZeroX387/OpenReader-Android/pull/17) от №683. [Дизайн и сценарии приёмки](docs/DESIGN_683_RU.md). Физическая приёмка обоих вариантов остаётся открытой.

## Варианты RC4 на проверке

[Phone и E-Ink](docs/EDITIONS_682_RU.md) поверх №682 и PR №15. Перевод Google Translate предусмотрен только в Phone. Для специализированных ридеров предназначена отдельная сборка E-Ink. Проверки №682 ниже относятся к прошлой версии.

## Кандидат №682 — приёмка открыта

[Статус, сеть, решения владельца и документы](docs/RELEASE_682_RU.md). Проверенный исходный код [PR №14](https://github.com/ZeroX387/OpenReader-Android/pull/14) — `9bba266347ed27aa726593e9e44e57986ee6254a`. Сборка 0.4.20-rc3 передана для испытаний. Физическая приёмка телефона и Faust 7 не подтверждена. Публикации нет. Ниже история предыдущих этапов.

## Reader review branch `fix/reader-pagination-and-controls-631`

The [reader changes](https://github.com/ZeroX387/OpenReader-Android/commit/c3f0da553a5aba8f653789a574c6618c03626a9b) build on `9574ae6` from `fix/reader-formats-regression-631`. The text reader now overlays controls at the owner's request. Fixed-page PDF retains separate control areas. Paragraph indent and alignment share a single style range, including for quotes and paragraphs with wide word spacing.

Local results for `c3f0da5` on JDK 17, SDK 35 and Gradle 8.11.1 include 90 passing tests in 22 suites and a debug APK. An isolated Android API 37 emulator opened generated EPUB, FB2 and TXT books and the bundled binary DOC fixture. See the [test matrix](docs/FORMAT_REGRESSION_MATRIX.md) for coverage. The user's original files and physical phone remain unverified.

## Review branch `fix/legacy-doc-631` (base `4978c20`)

Two failing JVM cases reproduced imprecise DOC diagnostics for ZIP input and an OLE container missing WordDocument. The parser now distinguishes these cases and encrypted Office containers without exposing POI directory listings. Five focused tests passed locally (JDK 21, Kotlin 2.1.10, POI 5.5.1), including the 27,136-byte Apache SampleDoc.doc, style normalization and synthetic containers. Encryption markers were synthetic. A read-only copy also worked before the change. No reproduction of the reported large DOC delay, device rendering or original books. The table below describes the earlier #665 baseline.

## 1. Which revision to use

| Item | Confirmed value |
|---|---|
| Active implementation branch | `fix/reader-formats-regression-631` |
| Last source commit | `0f39054cd4ffd1eebf146ea32a527a4569ae082e` (18 Dec) |
| Verified candidate APK | [Build #665](https://github.com/ZeroX387/OpenReader-Android/actions/runs/50322617194) |
| APK artifact | `OpenLekt-debug`, expires 2027-01-17 unless replaced |
| Main branch | `12dc8e098c32d464f30e158d8a2bcbac8d6912e3` (20 Dec) |
| Main build | [#666](https://github.com/ZeroX387/OpenReader-Android/actions/runs/50602845782), NOT the regression candidate |

At the time of this check, the regression branch was [43 commits ahead and 6 behind main](https://github.com/ZeroX387/OpenReader-Android/compare/main...fix/reader-formats-regression-631). Do not switch to main and assume the fixes are there. Do not merge or rebase blindly. A subsequent documentation-only commit may change the head SHA without changing the source; check ancestry and diff before starting.

## 2. Build and configuration

- `versionName = "0.4.19-beta"`; CI versionCode is run number + 100 (#665 = 765).
- `applicationId = com.openreader`, minSdk 26, compileSdk/targetSdk 35, JVM 17.
- Kotlin, Jetpack Compose, Material 3. Preserve permanent signing key and compatible upgrades.
- Build #665: JVM unit tests, debug APK assembly, permanent-key signing and artifact upload all **success**. Versioned release publication was skipped (not a tag run).
- This is verified against the CI job, not a fresh local build. No new physical-device or original-file testing was performed for this documentation update.

## 3. User-reported regressions and status

Original regression report: build #631. The user says the original sample files open in another reader; treat those samples as useful reproduction inputs, not as inherently corrupted. See `docs/BUILD_631_REGRESSION_SPEC.md` for the full five-task specification, requirements and acceptance matrix.

| Format | Report from #631 | Changes present in #665 source | Remaining verification / work |
|---|---|---|---|
| FB2 | Crash on open | UTF-16 signature handling, XML regression test, import diagnostics | Reproduce original crash, verify real FB2, formatting and no crash on invalid input |
| TXT | Top/bottom lines outside reading area | UTF-16 handling, actual inner viewport measurement in Compose and matching effective text style | Check bounds and no repeated/missing lines on device; font sizes, panels, orientation, progress |
| EPUB | Wrong starting location, extra bottom line, suspicious spacing | OPF/spine ordering, linear=no handling, XML decoding, text signature for position, viewport changes | Fresh vs saved position, actual book beginning/end, chapter transitions, author spacing and pagination |
| DOC | Some files fail, text outside bounds | Shared viewport changes; legacy DOC entry point `readLegacyDocText` remains distinct; no dedicated parser fix in the 43-commit comparison | Investigate binary DOC parser with original samples, logs and timing; verify bounds separately |
| DOCX | Some files fail, text outside bounds | XML document/relationships decoding and integration tests, shared viewport changes | Verify real documents, tables, styles, images, errors, bounds and performance |
| MOBI/AZW3 | MOBI crash on open | Exact decompressed ranges, boundary and DRM checks, integration tests | Test original compatible files and unsupported/malformed handling without crash |
| PDF | Fixed-page view/settings work poorly | Fit-to-width and fit-to-page, viewport centering, transform test, recalculates image matrix on layout changes | Verify on actual PDFs: zoom, pan, controls, page navigation, rotation and saved position |

No format is marked fully repaired until the relevant real-file acceptance tests pass. Green JVM tests do not establish device rendering correctness.

## 4. Code entry points worth inspecting first

- `app/src/main/java/com/openreader/MainActivity.kt`: routing and loading of reflow formats; `readerContentViewportSize` measurement layer, shared text style and clipped text viewport. At the baseline it uses padding 32 dp sides/top and 16 dp bottom for both measurement and rendering. Treat this as observed code, not a new design requirement; diagnose geometry before changing it.
- `TxtReader.kt`, `Fb2Reader.kt`, `EpubReader.kt`, `DocxReader.kt`, and `XmlEncoding.kt` in the same source package; inspect actual legacy DOC implementation via `readLegacyDocText`.
- `mobi/`: MOBI/KF6/KF8 handling; `pdf/`: `SimplePdfActivity.kt` and `PdfViewportTransform.kt`.
- `app/src/test/java/com/openreader/`: regression and integration tests for supported parsers and PDF geometry.

## 5. Verification gate

- [x] Current source candidate #665: successful CI JVM tests, signed APK, uploaded artifact.
- [ ] Install/test the candidate on the user's actual Android device without uninstalling an existing installation unnecessarily.
- [ ] Collect original problem-file samples locally (do not commit private books/documents), device, Android version, file size, open time, expected/observed behavior, and relevant sanitized Logcat.
- [ ] Verify each format separately, including valid, malformed and large inputs where applicable.
- [ ] Check top/bottom clipping, duplicate/missing lines, author formatting, first and last pages, position restore, settings, rotation/backgrounding and panel toggling.
- [ ] Verify library/full-screen behavior and saved progress, plus safe handling of unsupported files.
- [ ] Only after a fix is implemented and verified: run tests/build against the actual commit and record remaining limitations before owner review.

Historical note: in November the user reported a slow/failing DOC (~5.72 MB, ~1,600 pages) and PDF (~2.86 MB, 596 pages). These are useful reproduction clues, not proven current causes or confirmed #665 results.

## Feedback on signed #669 — review branch fix/reader-669-feedback

Based on PR #5 head `6aeaa48`. The owner reported correct TXT/FB2/EPUB bounds on #669.
This branch keeps those text insets and changes EPUB inter-block whitespace, large
XHTML processing, DOCX detection under .doc, PDF controls and correction handling.
The original books were unavailable. The generic DOC failure and PDF page margins
remain unidentified. See [test notes](docs/FEEDBACK_669.md). No device acceptance yet.

## Smart library candidate (PR #7)

The [review branch](https://github.com/ZeroX387/OpenReader-Android/pull/7)
starts at PR #6 head `5e480c2` (signed #670). Both stages are present. This
candidate has no dependency on merging #5 or #6. See [smart library checks,
permissions and limitations](docs/SMART_LIBRARY.md). Device acceptance and
a permanently signed build of the combined changes are separate gates.
