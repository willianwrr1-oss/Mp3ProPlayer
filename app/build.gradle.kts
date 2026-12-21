import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Número da versão = primeiro título "## x.y.z" do histórico de versões do app.
val appVersionName: String = file("src/main/assets/historico.txt").readLines()
    .firstNotNullOfOrNull { Regex("^##\\s+(\\d+(?:\\.\\d+)*)").find(it)?.groupValues?.get(1) }
    ?: "1.0.0"

android {
    namespace = "com.willian.mp3pro"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.willian.mp3pro"
        minSdk = 33
        targetSdk = 34
        // No GitHub, o workflow calcula VERSION_CODE (minutos desde 1970): sempre cresce, mesmo
        // que o repositório seja recriado, e o Android só atualiza por cima se ele subir.
        // Fora do GitHub (compilação local) cai no número da execução ou em 2.
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull()
            ?: maxOf(2, System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 2)
        // Fonte única da versão: primeiro "## x.y.z" de src/main/assets/historico.txt.
        versionName = appVersionName

        // Repositório de onde a função Update lê as Releases (o GitHub informa durante o build).
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: ""}\"")

        // Data da compilação, mostrada em "Sobre" como a data da última atualização.
        buildConfigField(
            "String", "BUILD_DATE",
            "\"${LocalDate.now(ZoneId.of("America/Sao_Paulo")).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))}\""
        )
    }

    signingConfigs {
        // Chave fixa e guardada no projeto: sem ela, cada compilação no GitHub gera uma
        // assinatura nova e o Android recusa instalar por cima da versão anterior.
        create("fixa") {
            storeFile = file("mp3pro.jks")
            storePassword = "mp3pro-app-2026"
            keyAlias = "mp3pro"
            keyPassword = "mp3pro-app-2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("fixa")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE,LICENSE.txt,NOTICE,NOTICE.txt,DEPENDENCIES}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.core:core-ktx:1.13.1")

    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Futures usados na biblioteca de mídia (Android Auto).
    implementation("com.google.guava:guava:33.2.1-android")
    // Leitor do pacote do modelo de voz (letra por IA, quando disponível).
    implementation("org.apache.commons:commons-compress:1.26.2")
}
