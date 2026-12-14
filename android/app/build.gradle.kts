plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "vn.tv3.instructir"
    compileSdk = 35

    defaultConfig {
        applicationId = "vn.tv3.instructir"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    // The restoration engine maps the model with AssetManager.openFd, so the
    // .tflite entry must stay uncompressed in the APK.
    androidResources {
        noCompress += "tflite"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":restoration-engine"))
    implementation(project(":yolo-engine"))

    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Navigation + ViewModel/StateFlow layer for the three screens.
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

// Package TV2's 15-sample COCO val2017 GT evaluation dataset (before + gt_masks + manifest.json)
// into APK assets when generated locally via tools/yolo/prepare_eval_dataset.py (~7.5 MB).
val generatedEvalAssets = layout.buildDirectory.dir("generated/yolo-eval-assets")
val stageYoloEvalDataset = tasks.register<Copy>("stageYoloEvalDataset") {
    val datasetRoot = file("../../datasets/yolo_eval_coco")
    onlyIf { File(datasetRoot, "manifest.json").isFile }
    from(datasetRoot) {
        include("manifest.json", "before/**", "gt_masks/**")
        into("yolo_eval_dataset")
    }
    into(generatedEvalAssets)
}
android.sourceSets["main"].assets.srcDir(generatedEvalAssets)
tasks.named("preBuild").configure { dependsOn(stageYoloEvalDataset) }
