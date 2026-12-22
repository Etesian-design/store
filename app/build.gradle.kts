plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.bompotis.etesian.store"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.bompotis.etesian.store"
        minSdk = 31
        targetSdk = 37
        // Releases pass the version (-PstoreVersion=1.2.3): versionCode 10203, so every release upgrades.
        val v = (project.findProperty("storeVersion") as String?) ?: "0.1.0"
        versionName = v
        versionCode = v.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.etesian.ui.toolbar)
    implementation(libs.etesian.ui.fastscroll)
    testImplementation(libs.junit)
}
