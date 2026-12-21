plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 1.5.1 (vc21): forca a TV a substituir a 1.5.0 e permite conferir a
// build nas Configuracoes. O workflow atual ainda passa 20/1.5.0 por
// propriedade, por isso o piso abaixo ignora valores antigos.
val brproVersionCode = maxOf(providers.gradleProperty("brproVersionCode").orNull?.toIntOrNull() ?: 21, 21)
val brproVersionName = providers.gradleProperty("brproVersionName").orNull
    ?.takeIf { it != "1.5.0" } ?: "1.5.1"

android {
    namespace = "com.viraplay.player"
    compileSdk = 36

    defaultConfig {
        // Use -PbrproTargetAbi=arm64-v8a (or armeabi-v7a) to create a smaller
        // debug APK for just that device CPU. Leave unset for the Play AAB.
        val targetAbi = providers.gradleProperty("brproTargetAbi").orNull
        if (targetAbi in listOf("arm64-v8a", "armeabi-v7a", "x86_64")) {
            ndk { abiFilters.add(targetAbi!!) }
        }
        applicationId = "com.brpro.android"
        minSdk = 24
        targetSdk = 36
        versionCode = brproVersionCode
        versionName = brproVersionName
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            val signingPath = System.getenv("BRPRO_KEYSTORE_PATH")
            if (!signingPath.isNullOrBlank()) {
                storeFile = file(signingPath)
                storePassword = System.getenv("BRPRO_STORE_PASSWORD")
                keyAlias = System.getenv("BRPRO_KEY_ALIAS")
                keyPassword = System.getenv("BRPRO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            buildConfigField("boolean", "PLAY_STORE_BUILD", "false")
        }
        getByName("release") {
            // AAB da Play (bundleRelease) nao expoe adulto nem com PIN.
            // APK direto (assembleRelease, TV/projetor/celular) mantem o
            // fluxo PIN: categoria aparece com PIN, pede PIN e libera
            // so na sessao. Antes era true nos dois e o adulto sumia.
            val playBundle = gradle.startParameter.taskNames.any {
                it.contains("bundle", ignoreCase = true)
            }
            buildConfigField("boolean", "PLAY_STORE_BUILD", playBundle.toString())
            // Google Play AAB: shrink unused bytecode/resources. Native codecs
            // remain supported; AAB handles ABI-specific delivery.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val signingPath = System.getenv("BRPRO_KEYSTORE_PATH")
            if (!signingPath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    packaging {
        jniLibs {
            // .so nao comprimidas e alinhadas no APK/AAB (mapeamento
            // direto, compativel com pagina de 16 KB). Explicito para
            // nao depender do padrao do AGP.
            useLegacyPackaging = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":shared"))

    val composeBom = platform("androidx.compose:compose-bom:2026.06.00")
    implementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")

    implementation("org.videolan.android:libvlc-all:3.7.0")

    // Aviso da Play (fragment < 1.2.1) era da 1.4.7 publicada; a 1.5.0 nao
    // declara fragment. A constraint so eleva a versao se alguma
    // dependencia transitiva trouxer fragment antigo; sem transitiva,
    // nada e adicionado ao app.
    constraints {
        implementation("androidx.fragment:fragment:1.8.9")
    }

    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
}
