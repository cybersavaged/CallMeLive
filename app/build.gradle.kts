plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Short commit SHA embedded in BuildConfig so every device-validation report
// can cite the exact build it came from. "unknown" when building outside a
// git checkout (e.g. from a source tarball).
val gitCommit: String = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short", "HEAD") }
        .standardOutput.asText.get().trim()
}.getOrDefault("unknown")

android {
    namespace = "com.callmelive"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.callmelive"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.4.0-build004"
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

// Robolectric normally downloads its android-all jars from Maven Central at test
// execution time, which makes CI tests depend on network reliability (this caused
// real CI failures). Resolving the exact artifacts here and copying them into a
// directory handed to Robolectric makes unit tests hermetic.
// @Config(sdk = [34]) runs the sandbox on SDK 34, but Robolectric also resolves
// the app's targetSdk (35) jar while loading the app package. Each jar is
// resolved via a detached configuration because a shared configuration would
// version-conflict resolve them down to a single android-all version.
val robolectricDependencyCoordinates = listOf(
    "org.robolectric:android-all-instrumented:14-robolectric-10818077-i7",
    "org.robolectric:android-all-instrumented:15-robolectric-12650502-i7",
)

val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")

val copyRobolectricDeps = tasks.register<Copy>("copyRobolectricDeps") {
    from(
        robolectricDependencyCoordinates.map { coordinates ->
            configurations.detachedConfiguration(dependencies.create(coordinates))
        },
    )
    into(robolectricDepsDir)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.ktx)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    implementation(libs.tensorflow.lite)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core.ktx)
    testImplementation(libs.androidx.test.junit)
}

tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricDeps)
    systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
