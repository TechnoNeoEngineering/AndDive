// Modified for AndDive 0.0.1 by C.Bharatisenthil Kumar.
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0"
}

// Only this checkout can opt in. Never substitute a new debug key on a signing error.
val localOptions = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val usePatchKey = localOptions.getProperty("anddive.usePatchKey", "false").toBooleanStrict()

// Release credentials remain separate from the local debug configuration.
val releaseInputs = listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
    .associateWith { providers.environmentVariable(it).orNull }
val checkReleaseSigning = tasks.register("checkReleaseSigning") {
    doLast {
        releaseInputs.forEach { (key, value) -> require(!value.isNullOrBlank()) { "Missing $key" } }
        val key = File(releaseInputs.getValue("KEYSTORE_FILE")!!)
        require(key.isAbsolute && key.isFile &&
            !key.canonicalFile.toPath().startsWith(rootDir.canonicalFile.toPath())) {
            "KEYSTORE_FILE must be an absolute path to a file outside the checkout"
        }
    }
}

android {
    namespace = "io.agents.pokeclaw"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    signingConfigs {
        if (usePatchKey) {
            getByName("debug") {
                val dir = File(System.getProperty("user.home"), ".android/anddive").canonicalFile
                val key = dir.resolve("patch.p12")
                val credentials = dir.resolve("debug.properties")
                require(listOf(key, credentials).all {
                    it.isFile && !it.canonicalFile.toPath().startsWith(rootDir.canonicalFile.toPath())
                }) { "AndDive debug signing requires the external patch key and credentials" }
                val props = Properties().apply { credentials.inputStream().use { load(it) } }
                val alias = requireNotNull(props.getProperty("alias"))
                val password = requireNotNull(props.getProperty("password"))
                val store = KeyStore.getInstance("PKCS12")
                key.inputStream().use { store.load(it, password.toCharArray()) }
                require(store.isKeyEntry(alias)) { "Missing AndDive patch key entry" }
                val digest = MessageDigest.getInstance("SHA-256")
                    .digest(store.getCertificate(alias).encoded).joinToString("") { "%02x".format(it) }
                require(digest == "ea47cd4378842bfa7a14e3f2b3f30a7eb6fb90d7ac5a0b6e3998df584e9bb70a") {
                    "Unexpected AndDive patch certificate"
                }
                storeFile = key
                storeType = "PKCS12"
                storePassword = password
                keyAlias = alias
                keyPassword = password
            }
        }
        create("release") {
            storeFile = releaseInputs["KEYSTORE_FILE"]?.let { File(it) }
            storePassword = releaseInputs["KEYSTORE_PASSWORD"]
            keyAlias = releaseInputs["KEY_ALIAS"]
            keyPassword = releaseInputs["KEY_PASSWORD"]
        }
    }

    defaultConfig {
        applicationId = "tech.agnisystems.anddive"
        minSdk = 28
        targetSdk = 36
        versionCode = 36
        versionName = "0.0.1"
        buildConfigField("String", "APP_ORIGIN", "\"AndDive by C.Bharatisenthil Kumar | github.com/TechnoNeoEngineering/AndDive\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }


    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }

    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.gson)


    implementation(libs.oapi.sdk)
    implementation(libs.dingtalk)


    // LangChain4j (exclude JDK http-client, use OkHttp adapter for Android)
    implementation(libs.langchain4j.core)
    implementation(libs.langchain4j.openai) {
        exclude(group = "dev.langchain4j", module = "langchain4j-http-client-jdk")
    }
    implementation(libs.langchain4j.anthropic) {
        exclude(group = "dev.langchain4j", module = "langchain4j-http-client-jdk")
    }
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.utilcode)
    implementation(libs.ok2curl)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.mmkv)
    implementation(libs.adapter)
    implementation(libs.glide)
    implementation(libs.glide.transformations)
    implementation(libs.easyfloat)


    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2025.05.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // LiteRT-LM on-device LLM inference (Google AI Edge)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")

    // ZXing 二维码/条形码扫描
    implementation(libs.zxing)

    // NanoHTTPD 嵌入式 HTTP 服务器（局域网配置服务）
    implementation(libs.nanohttpd)


    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(checkReleaseSigning)
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                val fileName = "AndDive.apk"
                output.outputFileName.set(fileName)
            }
        }
    }
}
