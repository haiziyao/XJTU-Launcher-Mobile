import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "cn.xjtu.launcher"
    compileSdk = 35
    defaultConfig {
        applicationId = providers.gradleProperty("appId").getOrElse("cn.xjtu.launcher.preview")
        manifestPlaceholders["appLabel"] = providers.gradleProperty("appLabel").getOrElse("XJTU Launcher")
        minSdk = 26
        targetSdk = 35
        ndk { abiFilters += "arm64-v8a" }
        val preview = JsonSlurper().parse(rootProject.file("../dev-tools/release.json")) as Map<*, *>
        versionCode = providers.gradleProperty("previewCode").orNull?.toInt() ?: preview["android"] as Int
        versionName = "0.1.0-preview.$versionCode"
        val url = providers.gradleProperty("updateUrl").getOrElse("https://xjtu-launcher.cn/mobile/preview/latest.json")
        require(url.all { it.code in 33..126 && it !in "\\\"" })
        buildConfigField("String", "UPDATE_URL", "\"$url\"")
        buildConfigField("String", "CHANNEL", "\"preview\"")
    }
    buildTypes { getByName("debug") { isDebuggable = false } }
    // Only a locally supplied, trusted build-time plugin. Public builds need no assets.
    providers.gradleProperty("seatPluginAssets").orNull?.let { directory ->
        require(file(directory).resolve("seat-plugin/index.html").isFile())
        val layoutScript = rootProject.file("preview/seat_layout.py")
        val staged = layout.buildDirectory.dir("generated/seatAssets")
        val stageSeatAssets = tasks.register<Sync>("stageSeatAssets") {
            from(file(directory))
            into(staged)
            inputs.files(layoutScript, layoutScript.resolveSibling("seat_layout.css"))
            doLast {
                val plugin = staged.get().dir("seat-plugin").asFile
                val process = ProcessBuilder("python3", layoutScript.path, plugin.path).inheritIO().start()
                check(process.waitFor() == 0) { "Cannot stage seat layout" }
            }
        }
        sourceSets["main"].assets.srcDir(staged)
        tasks.named("preBuild") { dependsOn(stageSeatAssets) }
    }
    // Optional, prebuilt private viewer. Never copy the source tree or review fixtures.
    val roomSource = providers.environmentVariable("LAUNCHER_ROOM_PLUGIN").orNull
        ?.let { file(it) } ?: rootProject.file("../../XJTU-Launcher-Private/target/room-assets/room-plugin")
    if (roomSource.resolve("index.html").isFile) {
        val staged = layout.buildDirectory.dir("generated/roomAssets")
        val stageRoomAssets = tasks.register<Sync>("stageRoomAssets") {
            from(roomSource) { include("index.html"); into("room-plugin") }
            into(staged)
        }
        sourceSets["main"].assets.srcDir(staged)
        tasks.named("preBuild") { dependsOn(stageRoomAssets) }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("native"))
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.core:core-ktx:1.16.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    if (providers.gradleProperty("calendarTest").isPresent) {
        testImplementation("org.robolectric:robolectric:4.14.1")
        testImplementation("androidx.compose.ui:ui-test-junit4")
        debugImplementation("androidx.compose.ui:ui-test-manifest")
    }
    testImplementation("org.json:json:20240303")
}

tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    if (providers.gradleProperty("hostJni").isPresent) {
        val nativeDir = rootProject.file("../rust/target/debug")
        inputs.files(fileTree(nativeDir) { include("libxjtu_launcher_mobile.*") })
        systemProperty("java.library.path", nativeDir.absolutePath)
        systemProperty("hostJni", "true")
        jvmArgs("-Xcheck:jni")
    }
}

// Rebuild the JNI library on clean IDE builds too.
val preparePreview by tasks.registering(Exec::class) {
    outputs.dir(layout.buildDirectory.dir("native"))
    outputs.upToDateWhen { false }
    workingDir(rootProject.projectDir)
    if (System.getProperty("os.name").lowercase().contains("win")) {
        commandLine("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "prepare-preview.ps1")
    } else {
        commandLine("bash", "prepare-preview.sh")
    }
}
tasks.named("preBuild") { dependsOn(preparePreview) }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
if (providers.gradleProperty("calendarTest").isPresent) kotlin.sourceSets["test"].kotlin.srcDir("src/calendarTest/java")
