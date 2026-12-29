# Проверка 0.4.20-rc2 и rc3 поверх №679

Исходный [отчёт release-audit](https://github.com/ZeroX387/OpenReader-Android/actions/runs/52601907864) для №679. Ветка release/audit-679. Изменений в наборе зависимостей нет.

## Все 102 предупреждения lint №679

| Категория | Количество | Вывод |
|---|---:|---|
| UseKtx | 87 | Предложения по стилю Kotlin. Не заменять массово операции SharedPreferences, где важна синхронная запись commit. |
| GradleDependency | 6 | Два объявления Compose BOM, Activity, Lifecycle, test runner и JUnit AndroidX. Протестировать обновления отдельно, учитывая minSdk 26. |
| TrustAllX509TrustManager | 3 | Методы доверия внутри bcpkix-jdk15to18 1.72 из PDFBox. Приложение не регистрирует собственный TrustManager, SSLContext или проверку имени хоста. Не отключать проверку сертификатов. До публикации проверить обновление совместимого комплекта BC и доступность этих путей через SDK. Предупреждения оставлены видимыми. |
| OldTargetApi | 1 | target 35, min 26. Не поднимать без тестов поведения Android 16 и проверки требований магазина. |
| ScopedStorage | 1 | MANAGE_EXTERNAL_STORAGE только для поиска по общим файлам. Обосновать перед магазином либо выпустить отдельный SAF-вариант. |
| AppBundleLocaleChanges | 1 | Оба APK содержат все локали. При переходе на AAB понадобится управление языковыми пакетами. |
| ClickableViewAccessibility | 1 | В PDF GestureDetector передаёт одиночное нажатие в performClick после исключения двойного нажатия и жеста масштаба. Есть отдельный OnClickListener. Для узких панелей добавлены именованные стрелки. Нужен настоящий TalkBack. |
| UnclosedTrace | 1 | В ReaderTracing закрытие в finally, release обходит трассировку. |
| ModifierParameter | 1 | Порядок аргументов Compose. Нет изменения поведения. |

## Данные и сеть

* В release проверка обновлений GitHub отключена через BuildConfig.DEBUG. Запрос модели по HTTPS отправляется по кнопке русского OCR при отсутствии проверенной копии. В запросе нет страницы. Проверяются размер 3 861 738 байт и SHA-256, редиректы запрещены. RC2 явно запрещает незашифрованный трафик через настройки Android также на API 26–27. Это не доказывает поведения сторонних нативных стеков.
* ML Kit Latin OCR встроен. Для перевода нужны модели Google. Локальная обработка может сопровождаться служебной телеметрией, включая данные установки, устройства и операций. Наличие компонентов Firebase и DataTransport в графе не доказывает фактическую отправку каждого поля. [Описание SDK](https://developers.google.com/ml-kit/android-data-disclosure). Перед публикацией записать домены и объёмы в чистой установке, в простое, при чтении, OCR, переводе и после отказа от сети. Не подменять TLS и не передавать личные книги.
* Разрешения [в декларации](STORE_DECLARATION_676.md). Сканер использует READ_EXTERNAL_STORAGE до API 29 и отдельное системное разрешение на Android 11+. Папка и выбор отдельного документа доступны без широкого разрешения. Внешнее открытие может создать внутреннюю копию. BookShareProvider закрыт и выдаёт временный доступ к выбранному файлу для чтения.
* allowBackup=false, fullBackupContent=false, правила dataExtractionRules исключают файлы, базы, настройки и внешнюю область из облачного и локального переноса. На реальном OEM проверить перенос отдельно. Сверить [политику](PRIVACY_DRAFT_RU.md) и [соглашение](TERMS_DRAFT_RU.md) после сетевых измерений.

## Приёмка

Сверить [чек-лист](RELEASE_020_RC1.md) на телефоне и Faust 7. Исходные книги, реальные сканы, крупный шрифт и TalkBack требуют отдельной проверки. Оригинальная строка «Аннотация» в существующем FB2-представлении сохранена ради смещений закладок. Атрибуция Google по-английски. Тест ресурсов не равнозначен вычитке носителями языка.

## Лицензии

В №681 проверены 113 разрешённых артефактов. 37 указали лицензию непосредственно в POM. У 76 требуется сверить родительский POM или условия проекта. [Отчёт](https://github.com/ZeroX387/OpenReader-Android/actions/runs/52609509089/artifacts/18182791797) включает также несколько бинарных классов с совпавшими именами, они не являются лицензиями. При проверке APK обнаружено, что слияние ресурсов не сохранило все уведомления. В RC3 задача collectReaderNotices извлекает тексты из AAR/JAR и индексов Google. В настройках текст отображается частями. Не включаются классы .class. Скрипт не присваивает права на распространение и не заменяет сверку поставщиков.

Дополнены [уведомления](../app/src/main/res/raw/third_party.txt) по версиям [Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0) для [libjpeg 9f](https://www.ijg.org/files/jpegsrc.v9f.tar.gz) и [libpng 1.6.48](https://github.com/pnggroup/libpng/blob/v1.6.48/LICENSE). Нативная Leptonica 1.85.0, BSD-2-Clause. Внешняя модель tessdata_fast rus 4.1.0, Apache-2.0. Шрифт Merriweather имеет отдельную OFL. Условия моделей ML Kit и Google Play services проверять у поставщика, не распространять скачанные пакеты в APK.

Ниже инвентарь Gradle releaseRuntimeClasspath №679 с разрешёнными версиями, включая платформенные зависимости. Приведены основные семейства лицензий для сверки. Граф также включает метаданные. Поштучная проверка вложенных NOTICE и условий SDK перед публикацией обязательна.

| Модуль | Версия | Основные условия для проверки |
|---|---|---|
| androidx.activity:activity | 1.10.1 | Apache-2.0 |
| androidx.activity:activity-compose | 1.10.1 | Apache-2.0 |
| androidx.activity:activity-ktx | 1.10.1 | Apache-2.0 |
| androidx.annotation:annotation | 1.8.1 | Apache-2.0 |
| androidx.annotation:annotation-experimental | 1.4.1 | Apache-2.0 |
| androidx.annotation:annotation-jvm | 1.8.1 | Apache-2.0 |
| androidx.appcompat:appcompat | 1.6.1 | Apache-2.0 |
| androidx.appcompat:appcompat-resources | 1.6.1 | Apache-2.0 |
| androidx.arch.core:core-common | 2.2.0 | Apache-2.0 |
| androidx.arch.core:core-runtime | 2.2.0 | Apache-2.0 |
| androidx.autofill:autofill | 1.0.0 | Apache-2.0 |
| androidx.collection:collection | 1.4.4 | Apache-2.0 |
| androidx.collection:collection-jvm | 1.4.4 | Apache-2.0 |
| androidx.collection:collection-ktx | 1.4.4 | Apache-2.0 |
| androidx.compose:compose-bom | 2025.02.00 | Apache-2.0 |
| androidx.compose.animation:animation | 1.7.8 | Apache-2.0 |
| androidx.compose.animation:animation-android | 1.7.8 | Apache-2.0 |
| androidx.compose.animation:animation-core | 1.7.8 | Apache-2.0 |
| androidx.compose.animation:animation-core-android | 1.7.8 | Apache-2.0 |
| androidx.compose.foundation:foundation | 1.7.8 | Apache-2.0 |
| androidx.compose.foundation:foundation-android | 1.7.8 | Apache-2.0 |
| androidx.compose.foundation:foundation-layout | 1.7.8 | Apache-2.0 |
| androidx.compose.foundation:foundation-layout-android | 1.7.8 | Apache-2.0 |
| androidx.compose.material:material-icons-core | 1.7.8 | Apache-2.0 |
| androidx.compose.material:material-icons-core-android | 1.7.8 | Apache-2.0 |
| androidx.compose.material:material-icons-extended-android | 1.7.8 | Apache-2.0 |
| androidx.compose.material:material-ripple | 1.7.8 | Apache-2.0 |
| androidx.compose.material:material-ripple-android | 1.7.8 | Apache-2.0 |
| androidx.compose.material3:material3-android | 1.3.1 | Apache-2.0 |
| androidx.compose.runtime:runtime | 1.7.8 | Apache-2.0 |
| androidx.compose.runtime:runtime-android | 1.7.8 | Apache-2.0 |
| androidx.compose.runtime:runtime-saveable | 1.7.8 | Apache-2.0 |
| androidx.compose.runtime:runtime-saveable-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-geometry | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-geometry-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-graphics | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-graphics-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-text | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-text-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-tooling-preview-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-unit | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-unit-android | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-util | 1.7.8 | Apache-2.0 |
| androidx.compose.ui:ui-util-android | 1.7.8 | Apache-2.0 |
| androidx.concurrent:concurrent-futures | 1.1.0 | Apache-2.0 |
| androidx.core:core | 1.13.1 | Apache-2.0 |
| androidx.core:core-ktx | 1.13.1 | Apache-2.0 |
| androidx.core:core-viewtree | 1.0.0 | Apache-2.0 |
| androidx.cursoradapter:cursoradapter | 1.0.0 | Apache-2.0 |
| androidx.customview:customview | 1.0.0 | Apache-2.0 |
| androidx.customview:customview-poolingcontainer | 1.0.0 | Apache-2.0 |
| androidx.drawerlayout:drawerlayout | 1.0.0 | Apache-2.0 |
| androidx.emoji2:emoji2 | 1.3.0 | Apache-2.0 |
| androidx.emoji2:emoji2-views-helper | 1.3.0 | Apache-2.0 |
| androidx.exifinterface:exifinterface | 1.0.0 | Apache-2.0 |
| androidx.fragment:fragment | 1.3.6 | Apache-2.0 |
| androidx.graphics:graphics-path | 1.0.1 | Apache-2.0 |
| androidx.interpolator:interpolator | 1.0.0 | Apache-2.0 |
| androidx.lifecycle:lifecycle-common | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-common-java8 | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-common-jvm | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata-core | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-livedata-core-ktx | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-process | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-android | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-compose | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-compose-android | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-ktx | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-runtime-ktx-android | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-android | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-ktx | 2.8.7 | Apache-2.0 |
| androidx.lifecycle:lifecycle-viewmodel-savedstate | 2.8.7 | Apache-2.0 |
| androidx.loader:loader | 1.0.0 | Apache-2.0 |
| androidx.profileinstaller:profileinstaller | 1.4.0 | Apache-2.0 |
| androidx.resourceinspection:resourceinspection-annotation | 1.0.1 | Apache-2.0 |
| androidx.savedstate:savedstate | 1.2.1 | Apache-2.0 |
| androidx.savedstate:savedstate-ktx | 1.2.1 | Apache-2.0 |
| androidx.startup:startup-runtime | 1.1.1 | Apache-2.0 |
| androidx.tracing:tracing | 1.0.0 | Apache-2.0 |
| androidx.vectordrawable:vectordrawable | 1.1.0 | Apache-2.0 |
| androidx.vectordrawable:vectordrawable-animated | 1.1.0 | Apache-2.0 |
| androidx.versionedparcelable:versionedparcelable | 1.1.1 | Apache-2.0 |
| androidx.viewpager:viewpager | 1.0.0 | Apache-2.0 |
| com.google.android.datatransport:transport-api | 2.2.1 | Apache-2.0 |
| com.google.android.datatransport:transport-backend-cct | 2.3.3 | Apache-2.0 |
| com.google.android.datatransport:transport-runtime | 2.2.6 | Apache-2.0 |
| com.google.android.gms:play-services-base | 18.5.0 | Google SDK / условия ML Kit |
| com.google.android.gms:play-services-basement | 18.4.0 | Google SDK / условия ML Kit |
| com.google.android.gms:play-services-mlkit-text-recognition | 19.0.1 | Google SDK / условия ML Kit |
| com.google.android.gms:play-services-mlkit-text-recognition-common | 19.1.0 | Google SDK / условия ML Kit |
| com.google.android.gms:play-services-tasks | 18.2.0 | Google SDK / условия ML Kit |
| com.google.android.odml:image | 1.0.0-beta1 | Google SDK / условия ML Kit |
| com.google.firebase:firebase-annotations | 16.0.0 | Apache-2.0 |
| com.google.firebase:firebase-components | 16.1.0 | Apache-2.0 |
| com.google.firebase:firebase-encoders | 16.1.0 | Apache-2.0 |
| com.google.firebase:firebase-encoders-json | 17.1.0 | Apache-2.0 |
| com.google.guava:listenablefuture | 1.0 | Apache-2.0 |
| com.google.mlkit:common | 18.11.0 | Google SDK / условия ML Kit |
| com.google.mlkit:text-recognition | 16.0.1 | Google SDK / условия ML Kit |
| com.google.mlkit:text-recognition-bundled-common | 17.0.0 | Google SDK / условия ML Kit |
| com.google.mlkit:translate | 17.0.3 | Google SDK / условия ML Kit |
| com.google.mlkit:vision-common | 17.3.0 | Google SDK / условия ML Kit |
| com.google.mlkit:vision-interfaces | 16.3.0 | Google SDK / условия ML Kit |
| com.squareup.okhttp3:okhttp | 3.0.0 | Apache-2.0 |
| com.squareup.okio:okio | 1.6.0 | Apache-2.0 |
| com.tom-roush:pdfbox-android | 2.0.27.0 | Apache-2.0 |
| com.zaxxer:SparseBitSet | 1.3 | Apache-2.0 |
| commons-codec:commons-codec | 1.20.0 | Apache-2.0 |
| commons-io:commons-io | 2.21.0 | Apache-2.0 |
| cz.adaptech.tesseract4android:tesseract4android | 4.9.0 | Apache-2.0 |
| javax.inject:javax.inject | 1 | Apache-2.0 |
| org.apache.commons:commons-collections4 | 4.5.0 | Apache-2.0 |
| org.apache.commons:commons-math3 | 3.6.1 | Apache-2.0 |
| org.apache.logging.log4j:log4j-api | 2.24.3 | Apache-2.0 |
| org.apache.poi:poi | 5.5.1 | Apache-2.0 |
| org.apache.poi:poi-scratchpad | 5.5.1 | Apache-2.0 |
| org.bouncycastle:bcpkix-jdk15to18 | 1.72 | Bouncy Castle (MIT) |
| org.bouncycastle:bcprov-jdk15to18 | 1.72 | Bouncy Castle (MIT) |
| org.bouncycastle:bcutil-jdk15to18 | 1.72 | Bouncy Castle (MIT) |
| org.commonmark:commonmark | 0.24.0 | BSD-2-Clause |
| org.jetbrains:annotations | 23.0.0 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib | 2.1.10 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib-common | 2.1.10 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib-jdk7 | 1.8.20 | Apache-2.0 |
| org.jetbrains.kotlin:kotlin-stdlib-jdk8 | 1.8.20 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.7.3 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-bom | 1.7.3 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-core | 1.7.3 | Apache-2.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm | 1.7.3 | Apache-2.0 |
| org.jsoup:jsoup | 1.18.3 | MIT |
