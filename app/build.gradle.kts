import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val readerEink = providers.gradleProperty("readerEink").orNull == "true"

android {
    sourceSets.getByName("main").java.srcDir(if (readerEink) "src/eink/java" else "src/phone/java")
    if (!readerEink) {
        sourceSets.getByName("test").java.srcDir("src/phoneTest/java")
        sourceSets.getByName("androidTest").java.srcDir("src/phoneAndroidTest/java")
    }
    namespace = "com.openreader"
    compileSdk = 35

    // Compress native libraries in sideload APKs. Android extracts only the installed ABI.
    packaging { jniLibs.useLegacyPackaging = true }
    buildTypes {
        release {
            // POI has desktop AWT references, Log4j optional OSGi paths and PDFBox
            // an optional JPEG2000 codec. Never hide these with blanket -dontwarn.
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    defaultConfig {
        if (providers.gradleProperty("readerArm").orNull == "true") {
            ndk { abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a")) }
        }
        applicationId = "com.openreader"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 4) + 100
        versionName = if (readerEink) "0.4.20-rc15-eink" else "0.4.20-rc15-phone"
        buildConfigField("boolean", "HAS_TRANSLATION", (!readerEink).toString())
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    if (!readerEink) implementation("com.google.mlkit:translate:17.0.3")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.commonmark:commonmark:0.24.0")
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.apache.poi:poi-scratchpad:5.5.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.02.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// AGP does not retain every dependency's META-INF and SDK resource notices.
// Rebuild this index from the actual release artifacts, without external requests.
val noticeRoot = layout.buildDirectory.dir("generated/openreaderNotices")
val collectReaderNotices = tasks.register("collectReaderNotices") {
    val runtime = configurations.named("releaseRuntimeClasspath")
    inputs.files(runtime)
    outputs.dir(noticeRoot)
    doLast {
        val groups = linkedMapOf<String, MutableSet<String>>()
        val pattern = Regex("(?i)^(license|notice|copying|copyright)([.]txt)?$|^third_party_licenses[.](json|txt)$")
        fun include(owner: String, body: String) {
            if (body.isNotBlank()) groups.getOrPut(body) { sortedSetOf() }.add(owner)
        }
        for (artifact in runtime.get().resolvedConfiguration.resolvedArtifacts.sortedBy { it.moduleVersion.id.toString() }) {
            if (artifact.file.extension !in listOf("aar", "jar")) continue
            val owner = artifact.moduleVersion.id.toString()
            val notices = mutableMapOf<String, ByteArray>()
            ZipFile(artifact.file).use { archive ->
                for (entry in archive.entries().asSequence()) {
                    val name = entry.name.substringAfterLast('/')
                    if (pattern.matches(name)) {
                        notices[entry.name] = archive.getInputStream(entry).use { it.readBytes() }
                    } else if (entry.name == "classes.jar") {
                        ZipInputStream(archive.getInputStream(entry)).use { nested ->
                            while (true) {
                                val item = nested.nextEntry ?: break
                                if (pattern.matches(item.name.substringAfterLast('/'))) notices[item.name] = nested.readBytes()
                            }
                        }
                    }
                }
            }
            for ((path, data) in notices) {
                if (path.endsWith("third_party_licenses.json")) {
                    val records = JsonSlurper().parseText(data.decodeToString()) as Map<*, *>
                    val raw = notices.getValue(path.removeSuffix("json") + "txt")
                    for ((name, fields) in records) {
                        val offsets = fields as Map<*, *>
                        val start = (offsets["start"] as Number).toInt()
                        val length = (offsets["length"] as Number).toInt()
                        include("$name ($owner)", raw.decodeToString(start, start + length, throwOnInvalidSequence = true))
                    }
                } else if (!path.endsWith("third_party_licenses.txt")) include(owner, data.decodeToString())
            }
        }
        check(groups.values.flatten().any { it.contains("com.google.mlkit:translate:") } == !readerEink) {
            "Translation notice does not match the selected edition"
        }
        val target = noticeRoot.get().file("dependency_notices.txt").asFile
        target.parentFile.mkdirs()
        target.bufferedWriter().use { writer ->
            groups.forEach { (body, owners) ->
                writer.appendLine(owners.joinToString("\n"))
                writer.appendLine(body).appendLine()
            }
        }
    }
}
android.sourceSets.getByName("main").assets.srcDir(noticeRoot)
tasks.named("preBuild").configure { dependsOn(collectReaderNotices) }
