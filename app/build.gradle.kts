import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.lexpira"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.tomevo.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 8
        versionName = "0.5.0-beta4"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("smoke") {
            initWith(getByName("release"))
            applicationIdSuffix = ".smoke"
            versionNameSuffix = "-smoke"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }

    val uploadVariables = listOf("LEXPIRA_UPLOAD_KEYSTORE", "LEXPIRA_UPLOAD_STORE_PASSWORD", "LEXPIRA_UPLOAD_KEY_ALIAS", "LEXPIRA_UPLOAD_KEY_PASSWORD")
    val configuredUploadVariables = uploadVariables.count { providers.environmentVariable(it).isPresent }
    require(configuredUploadVariables == 0 || configuredUploadVariables == uploadVariables.size) { "Configure all LEXPIRA_UPLOAD signing variables together." }
    val uploadStore = providers.environmentVariable("LEXPIRA_UPLOAD_KEYSTORE").orNull
    if (uploadStore != null) {
        val upload = signingConfigs.create("upload") {
            storeFile = file(uploadStore)
            storePassword = providers.environmentVariable("LEXPIRA_UPLOAD_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("LEXPIRA_UPLOAD_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("LEXPIRA_UPLOAD_KEY_PASSWORD").get()
        }
        buildTypes.getByName("release").signingConfig = upload
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

// Inventory is regenerated from the resolved graph. The release gate prevents a
// newly added SDK from being omitted from the bundled third-party notice report.
val releaseInventory = layout.buildDirectory.file("reports/dependencies/release-runtime.txt")
val exportReleaseDependencyInventory = tasks.register("exportReleaseDependencyInventory") {
    outputs.file(releaseInventory)
    outputs.upToDateWhen { false }
    doLast {
        val modules = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.allComponents
            .mapNotNull { it.id as? ModuleComponentIdentifier }.map { "${it.group}:${it.module}:${it.version}" }.sorted()
        releaseInventory.get().asFile.apply { parentFile.mkdirs(); writeText(modules.joinToString("\n", postfix = "\n")) }
    }
}
val verifyReleaseNotices = tasks.register("verifyReleaseNotices") {
    dependsOn(exportReleaseDependencyInventory)
    doLast {
        val notice = file("src/main/assets/legal/third-party.txt")
        check(notice.isFile) { "Generate notices with tools/release/build_notices.py before release." }
        val declared = notice.readLines().filter { it.startsWith("Coordinate: ") }.map { it.removePrefix("Coordinate: ") }.toSet()
        check(declared == releaseInventory.get().asFile.readLines().filter { it.isNotBlank() }.toSet()) {
            "Dependency notices are stale. Regenerate tools/release/build_notices.py from the release inventory."
        }
        check("Unresolved license metadata: 0" in notice.readText()) { "Resolve missing license metadata before release." }
        check("Copyleft metadata flags: 0" in notice.readText()) { "Review flagged license terms before release." }
    }
}
tasks.configureEach {
    if (name == "mergeReleaseAssets" || name == "mergeSmokeAssets") dependsOn(verifyReleaseNotices)
}
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:database"))
    implementation(project(":core:document"))
    implementation(project(":core:pdf"))
    implementation(project(":core:pdf-edit"))
    implementation(project(":core:input"))
    implementation(project(":core:security"))
    implementation(project(":core:ai:api"))
    implementation(project(":core:ai:domain"))
    implementation(project(":core:ai:provider-evren"))
    implementation(project(":core:ai:provider-openai"))
    implementation(project(":feature:library"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:research"))
    implementation(project(":feature:dictionary"))
    implementation(project(":core:dictionary"))
    implementation(project(":core:learning"))
    implementation(project(":feature:learning"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:ai-settings"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.profileinstaller)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
}
