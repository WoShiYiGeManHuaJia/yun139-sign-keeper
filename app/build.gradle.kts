import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** 本地私有配置（signing.properties，已被 .gitignore 排除）。
 *  仓库里不放签名密码、也不放领豆 deviceId —— 克隆者自己建一份即可。 */
val priv = Properties().apply {
    val f = rootProject.file("signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "top.wkbin.yun139"
    compileSdk = 34
    // 不写死 buildToolsVersion：由 AGP 按 compileSdk 自动挑选，
    // 避免使用者本地没装某个具体版本时直接构建失败。

    defaultConfig {
        applicationId = "top.wkbin.yun139"
        minSdk = 26
        targetSdk = 31
        versionCode = 81
        versionName = "1.70"
        // 领豆 deviceId 池：仓库里留空，本地 signing.properties 注入
        val pool = priv.getProperty("smidPool", "")
        buildConfigField("String", "SMID_POOL", "\"${pool.replace("\"", "\\\"")}\"")
    }
    signingConfigs {
        create("rel") {
            val sf = priv.getProperty("storeFile")?.takeIf { it.isNotBlank() }
            if (sf != null) {
                storeFile = rootProject.file(sf)
                storePassword = priv.getProperty("storePassword", "")
                keyAlias = priv.getProperty("keyAlias", "")
                keyPassword = priv.getProperty("keyPassword", "")
            }
        }
    }
    flavorDimensions += "distribution"
    productFlavors {
        create("self") {
            dimension = "distribution"
            applicationIdSuffix = ""   // top.wkbin.yun139（自用版，无密码门控）
            versionNameSuffix = ""
            buildConfigField("boolean", "REQUIRE_ACTIVATION", "false")
        }
        create("share") {
            dimension = "distribution"
            applicationIdSuffix = "share"   // top.wkbin.yun139share（分享版，密码激活）
            versionNameSuffix = "-share"
            buildConfigField("boolean", "REQUIRE_ACTIVATION", "true")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (priv.getProperty("storeFile")?.isNotBlank() == true) {
                signingConfig = signingConfigs.getByName("rel")
            }
        }
        /* 加固型：专门用于分享版交付。继承 release 的全部配置，额外开启
           R8 混淆 + 资源裁剪，自用版(release)完全不受影响。 */
        create("hardened") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    /* 侧载分发，不走 Google Play：关闭 lintVital 对 ExpiredTargetSdkVersion(targetSdk=31) 的强制中止，
       保持与 v1.7 完全一致的运行时语义（targetSdk/FGS/闹钟行为不变） */
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    buildFeatures {
        aidl = true
        buildConfig = true   // 启用 BuildConfig（REQUIRE_ACTIVATION 分流字段）
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
    implementation("androidx.annotation:annotation:1.3.0")
    implementation("androidx.core:core:1.13.1")
}
