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
        // The Etesian app key's certificate SHA-256 (hex), which releases of Etesian's own apps must be signed with.
        // A release passes its own signing key's (-PetesianKeySha256=); without it the Store trusts the key of the
        // first release it sees, as for any other GitHub repository.
        val key = ((project.findProperty("etesianKeySha256") as String?) ?: "").replace(":", "").lowercase()
        require(key.isEmpty() || Regex("[0-9a-f]{64}").matches(key)) { "etesianKeySha256 is not a SHA-256" }
        resValue("string", "etesian_key_sha256", key)
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    buildFeatures {
        resValues = true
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
    implementation(libs.etesian.ui.controls)
    implementation(libs.etesian.ui.fastscroll)
    testImplementation(libs.junit)
    // The real org.json for unit tests: android.jar's is only stubs there.
    testImplementation(libs.json)
}
