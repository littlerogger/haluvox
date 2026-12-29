import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Chave de publicação opcional: keystore.properties com storeFile, storePassword, keyAlias e keyPassword (fora do Git).
val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

// O pacote da Play Store já é dividido por processador pela própria loja.
val bundling = gradle.startParameter.taskNames.any { "bundle" in it.lowercase() }

android {
    namespace = "com.littlerogger.haluvox"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.littlerogger.haluvox"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "3.7"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // github: instala direto no celular e se atualiza sozinho. play: para a Play Store, sem atualizador e sem internet.
    flavorDimensions += "loja"
    productFlavors {
        create("github") {
            dimension = "loja"
            isDefault = true
            val address = providers.gradleProperty("haluvox.updates").getOrElse("https://api.github.com/repos/littlerogger/haluvox/releases/latest")
            buildConfigField("String", "UPDATES", "\"$address\"")
            // De onde vem a IA de colorir. Fica numa publicação só dela, que não conta como versão do app.
            val extras = providers.gradleProperty("haluvox.extras").getOrElse("https://github.com/littlerogger/haluvox/releases/download/colorir-1/")
            buildConfigField("String", "EXTRAS", "\"$extras\"")
        }
        create("play") { dimension = "loja" }
    }

    signingConfigs {
        keystore?.let { k ->
            create("release") {
                storeFile = rootProject.file(k.getProperty("storeFile"))
                storePassword = k.getProperty("storePassword")
                keyAlias = k.getProperty("keyAlias")
                keyPassword = k.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Sem chave própria, assina com a de depuração: serve para instalar no celular, não para a Play Store.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    splits {
        abi {
            isEnable = !bundling
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    androidResources {
        noCompress += listOf("webp", "tflite")
        localeFilters += listOf("en", "pt", "es")
    }
    // Todos os idiomas no pacote da Play Store: a pessoa pode escolher um que não é o do celular.
    bundle { language { enableSplit = false } }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.exif)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.mlkit.labeling)
    implementation(libs.mlkit.face)
    implementation(libs.mlkit.selfie)
    // Só o motor: a entrega de modelos pela Play Store viria com serviços de rede e de segundo plano que o app não usa.
    implementation(libs.litert) {
        exclude(group = "com.google.android.play")
        exclude(group = "com.google.guava")
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-guava")
    }

    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}
