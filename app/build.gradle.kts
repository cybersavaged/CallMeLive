plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.callmelive"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.callmelive"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-build001"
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
// a real CI failure). Resolving the exact artifact here and pointing Robolectric
// at the copied directory makes unit tests hermetic.
val robolectricDeps by configurations.creating {
    isCanBeConsumed = false
    isVisible = false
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

    // Robolectric 4.14.1 SDK 34 pre-instrumented android-all jar.
    robolectricDeps("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
}

tasks.withType<Test>().configureEach {
    doFirst {
        val robolectricDir = layout.buildDirectory.dir("robolectric-deps").get().asFile
        robolectricDir.mkdirs()
        copy {
            from(robolectricDeps)
            into(robolectricDir)
        }
        systemProperty("robolectric.dependency.dir", robolectricDir.absolutePath)
    }
}
