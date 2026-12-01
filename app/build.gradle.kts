plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "cxyra.agent"
    compileSdk = 37

    defaultConfig {
        /*
         * 包名：cxyra.tool。
         *
         * 必须与 bootstrap 里写死的 cxyra.term **等长**（都是 10 个字符）：
         * TermuxEnv 装好后做的是等长二进制替换（文本 + 419 个 ELF 里的绝对前缀），
         * 长度一变就会把 ELF 里的偏移撑坏。
         */
        applicationId = "cxyra.tool"

        applicationVariants.all {
            outputs.all {
                (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl)
                    .outputFileName = "Cxyra.tool.apk"
            }
        }
        minSdk = 26
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"

        // 设备与本项目 native 库只有 arm64：裁掉其他 ABI，避免 ML Kit 把 APK 撑大一倍
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    /*
     * 固定签名（与 DSH 手机版同一把钥匙）。
     *
     * 默认的 debug 签名是**每台机器各生成一把**，换环境构建出来的包签名就变，
     * Android 只允许同签名的包互相覆盖 —— 结果就是只能卸载重装，而卸载会清空
     * 会话与设置。所以这里优先用固定密钥：
     *   1) 环境变量 DSH_KEYSTORE 指定的路径；
     *   2) 源码根目录 .keys/dsh-release.keystore。
     * 两者都没有时退回默认 debug 签名，保证「拿到源码就能直接构建」。
     */
    val fixedKeystore: File? = System.getenv("DSH_KEYSTORE")
        ?.takeIf { it.isNotBlank() }
        ?.let { File(it) }
        ?.takeIf { it.isFile }

    signingConfigs {
        if (fixedKeystore != null) {
            create("fixed") {
                storeFile = fixedKeystore
                storePassword = System.getenv("DSH_STOREPASS")
                keyAlias = System.getenv("DSH_KEYALIAS") ?: "release"
                keyPassword = System.getenv("DSH_KEYPASS") ?: System.getenv("DSH_STOREPASS")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("fixed") ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("fixed") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        }
    }

    buildFeatures {
        compose = true
    }

    // sherpa-onnx 直接以 AssetManager 读取模型，必须保持不压缩
    androidResources {
        noCompress += listOf("onnx")
        // 内置 ffmpeg/ffprobe 是 gzip 过的二进制（assets 下 ffmpeg/ 目录里的 .bin）。
        //
        // 后缀故意不是 .gz：AAPT 会把 .gz 结尾的 assets 在打包时自动 gunzip，
        // 到设备上就变成未压缩的 ELF，运行时的 GZIPInputStream 直接报
        // "Not in GZIP format"。这里再用 noCompress 保证 .bin 也不会被二次压缩
        // 或改写 —— 运行时读到的一定是原始 gzip 字节。
        //
        // 注意：上面这段只能用 // 行注释。Kotlin 的块注释是**可嵌套**的，
        // 一旦正文里出现斜杠加星号（比如写 assets 下的通配路径），
        // 就会多开一层注释，把后面的代码整段吞掉。
        noCompress += listOf("bin")
    }

    /*
     * 打包时不调用 NDK 的 llvm-strip。
     *
     * 本机（Android 设备上的 Termux/toolchain）无法执行 SDK 里的
     * `llvm-strip` 可执行文件，`:app:stripDebugDebugSymbols` 会直接失败；
     * 而 debug 包并不需要剥离符号（体积大一点无所谓）。
     */
    packaging {
        jniLibs {
            keepDebugSymbols += listOf("**/*.so")
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation("androidx.compose.ui:ui:1.7.6")
    implementation("androidx.compose.ui:ui-graphics:1.7.6")
    implementation("androidx.compose.ui:ui-text:1.7.6")
    implementation("androidx.compose.foundation:foundation:1.7.6")
    implementation("androidx.compose.animation:animation:1.7.6")
    implementation("androidx.compose.material3:material3:1.3.1")
    implementation("top.yukonga.miuix.kmp:miuix-blur-android:0.9.3")
    implementation("dev.chrisbanes.haze:haze:1.2.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 无线调试：设备端 ADB 客户端（配对 / TLS 连接 / shell）
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    implementation("com.github.MuntashirAkon:sun-security-android:1.1")

    // 无视觉模型识图：离线 OCR（中文）+ 二维码/条码识别
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // 精确 token 计数（cl100k_base，对齐 tiktoken）
    implementation("com.knuddels:jtokkit:1.1.0")

}
