import com.android.build.api.artifact.SingleArtifact
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Absent for anyone who clones this repo without the release key. Release
// builds are then left unsigned rather than failing outright, which is the
// same arrangement LIFT Android uses.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val hasSigningConfig = keystorePropertiesFile.exists()
val keystoreProperties = Properties().apply {
    if (hasSigningConfig) load(keystorePropertiesFile.inputStream())
}

android {
    namespace = "com.dugcanlift.liftwear"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.dugcanlift.liftwear"
        minSdk = 30
        targetSdk = 37
        versionCode = 6
        versionName = "1.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasSigningConfig) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // A debug build installs under its own application id so it sits
        // beside a sideloaded release rather than replacing it -- the release
        // APK is what people download from the site, and re-flashing a debug
        // build over it would take their food log with it.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            if (hasSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    // Per-app language (Android 13 on): the locales are read from res/values-*, and
    // res/resources.properties names the default one. A Wear watch also follows its phone's language,
    // so the app needs no setting of its own.
    androidResources { generateLocaleConfig = true }
    // A word added in English and not in Spanish fails lint rather than showing English on a Spanish
    // screen. SpanishTableTest checks the same thing in the unit tests.
    lint { error += "MissingTranslation" }
    // The dependency list AGP embeds in an APK is encrypted with a Google key, so
    // F-Droid can't read it and rejects it. Play still gets it in
    // the App Bundle.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }
}
kotlin { jvmToolchain(17) }
// liftkit's captured-export fixtures live in its own test resources, which aren't on :wear's test
// classpath (only liftkit's main sourceSet is, via `implementation(project(":liftkit"))`). Hand the
// path across as a system property instead of duplicating the files.
tasks.withType<Test>().configureEach {
    systemProperty("liftkitFixturesDir", rootProject.projectDir.resolve("liftkit/src/test/resources/fixtures").absolutePath)
    // PhoneLinkManifestTest reads the manifest as a file rather than through Robolectric, so it
    // asserts about what ships. Declaring it an input means a manifest-only edit reruns the tests
    // instead of being reported as up to date -- the same arrangement LIFT Android uses.
    inputs.file("src/main/AndroidManifest.xml").withPathSensitivity(PathSensitivity.RELATIVE)
    // FaceResourceTest reads the code-free :face module's manifest, watch face and build file as
    // files, so editing any of them reruns it.
    systemProperty("faceDir", rootProject.projectDir.resolve("face").absolutePath)
    inputs.dir(rootProject.projectDir.resolve("face/src")).withPathSensitivity(PathSensitivity.RELATIVE).optional()
    inputs.file(rootProject.projectDir.resolve("face/build.gradle.kts")).withPathSensitivity(PathSensitivity.RELATIVE).optional()
    inputs.files(rootProject.projectDir.resolve("../.github/workflows/ci.yml"), rootProject.projectDir.resolve("../.github/workflows/release.yml"))
        .withPathSensitivity(PathSensitivity.NONE).optional()
}
// PermissionsPinTest pins the release APK's permissions to the privacy page. It reads the release
// variant's MERGED manifest -- this app's own plus every library's (Health Services, Compose for
// Wear OS), which is what an installed APK declares -- rather than src/main's, so a dependency that
// adds a permission is caught too. The file is an input of every unit test task, which makes
// testDebugUnitTest run processReleaseManifest first and rerun when a dependency bump changes the
// merged result.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val merged = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
        tasks.withType<Test>().configureEach {
            inputs.file(merged).withPropertyName("releaseMergedManifest").withPathSensitivity(PathSensitivity.NONE)
            jvmArgumentProviders.add(CommandLineArgumentProvider {
                listOf("-DreleaseMergedManifest=${merged.get().asFile.absolutePath}")
            })
        }
    }
}

dependencies {
    implementation(project(":liftkit"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.wear.input)
    implementation(libs.androidx.health.services.client)
    implementation(libs.androidx.watchface.complications.data.source)
    implementation(libs.wear.compose.material)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.zxing.core)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    // On-device test: renders the export QR on a round emulator, screenshots the display, masks it
    // to the circle a bezel would show, and decodes it (.github/workflows/qr-nightly.yml).
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.serialization.json) // to read the decoded envelope
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Guava is not this app's dependency. Health Services brings it in for `ListenableFuture`, and
    // HeartRateRecorder uses the library's `suspend` extensions so that Guava stays off the compile
    // classpath. Health Services 1.1.0 asks for 32.0.1-android, which has the CompactHashMap /
    // CompactHashSet / MapMakerInternalMap deserialization advisory (fixed in 33.7.2). A constraint
    // raises the version Gradle picks without adding a dependency, so the compile classpath is
    // unchanged and nothing here can start calling Guava by accident.
    constraints {
        implementation(libs.guava) {
            because("32.0.1-android from health-services-client has a deserialization advisory; 33.7.2 fixes it")
        }
    }
}
