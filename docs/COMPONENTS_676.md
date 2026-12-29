# Реестр компонентов после №676

Рабочая ведомость, не заменяет поставку полных лицензий. Основания — app/build.gradle.kts, [releaseRuntimeClasspath и исследование APK](https://github.com/ZeroX387/OpenReader-Android/actions/runs/52531568565/job/162526086310). Версии перепроверить после фиксации release.

| Компонент | Назначение | Условия и проверка |
|---|---|---|
| AndroidX Compose BOM 2025.02.00, Activity 1.10.1, Lifecycle 2.8.7, Kotlin и coroutines | Интерфейс и задачи | [AndroidX](https://github.com/androidx/androidx) и [Kotlin](https://github.com/JetBrains/kotlin), Apache 2.0. Включить уведомления конкретных артефактов. |
| Apache POI Scratchpad 5.5.1, Log4j API 2.24.3 | DOC и служебный API | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0), сохранить применимые NOTICE и проверить зависимости. |
| PDFBox Android 2.0.27.0 | Оглавление и текст | [Apache 2.0](https://github.com/TomRoush/PdfBox-Android). Проверить встроенные CMap, шрифты и дополнительные лицензии. |
| Bouncy Castle bcprov, bcpkix и bcutil jdk15to18 1.72 | Зависимости PDFBox | [Условия Bouncy Castle](https://www.bouncycastle.org/about/license/). Проверить уведомления и актуальность версий перед выпуском. |
| jsoup 1.18.3, commonmark-java 0.24.0 | HTML и Markdown | [MIT](https://jsoup.org/license), [BSD 2-Clause](https://github.com/commonmark/commonmark-java/blob/main/LICENSE.txt). Сохранить авторство и отказ от гарантий. |
| Merriweather, четыре начертания | Шрифт | Copyright 2016 The Merriweather Project Authors. Зарезервированное имя Merriweather. [SIL OFL 1.1 в приложении](../app/src/main/res/raw/merriweather_license.txt). |
| Google ML Kit Translation 17.0.3, Latin Text Recognition 16.0.1 | Перевод и OCR | Условия Google, [данные](https://developers.google.com/ml-kit/android-data-disclosure), [встроенная модель](https://developers.google.com/ml-kit/vision/text-recognition/v2/android), [требования перевода](https://developers.google.com/ml-kit/language/translation/translation-terms) и [атрибуция](https://docs.cloud.google.com/translate/attribution). Проверить оформление знака, предупреждения и экспортов. Не распространять отдельно модели перевода. |

## Решения и ограничения

На исходном варианте №676 четыре каталога ABI занимали вместе около 62,6 млн байт без сжатия. В тесте сжатые библиотеки перевода оставили обе ARM и обе x86 архитектуры. Встроенный латинский OCR увеличил универсальный APK примерно на 20 млн байт. При установке распаковка нативных файлов требует свободного места. ARM-версия не годится для устройств только с x86. Размер исполняемых файлов DEX до сжатия около 79 млн байт. Пробная сборка R8 с удалением ресурсов остановилась на отсутствующих ссылках, включая java.awt в POI, OSGi в Log4j и JP2Decoder в PDFBox. Не скрывать все предупреждения. Проверить достижимость зависимостей, точечные правила и тесты release отдельно.

[Junrar](https://github.com/junrar/junrar/blob/master/LICENSE) содержит условия UnRAR, включая ограничения на создание совместимого архиватора. До включения CBR нужны проверка разновидностей RAR, лицензии, ограничений распаковки и повреждённых книг. Для [DjVuLibre](https://djvu.sourceforge.net/) требуется проверить совместимость GPL с лицензированием всего приложения, поставку исходников, размер и поддержку нативных ABI. Эти форматы не зарегистрированы. Перед публикацией выгрузить полный граф зависимостей, скомпоновать LICENSE и NOTICE внутри приложения, проверить происхождение графики, актуальность компонентов и уязвимости. Ведомость пока не закрывает эти действия.
