plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.namwon.safetycheck"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.namwon.safetycheck"
        minSdk = 26
        targetSdk = 35
        versionCode = 43
        versionName = "1.2.30"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val ks = file("release.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KEY_ALIAS") ?: ""
                keyPassword = System.getenv("KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            // v1.0.2: 로그인 직후 앱 종료(크래시) 원인을 확실히 없애기 위해 R8 코드 축소·난독화를
            // 잠시 끕니다(isMinifyEnabled = false). R8 관련 규칙(proguard-rules.pro)은 그대로 보강해
            // 두었으니, 실기기에서 충분히 검증된 다음 버전에서 다시 켤 수 있습니다.
            // 보안은 firestore.rules(서버 규칙)와 해시 검증이 담당하며 난독화에 의존하지 않습니다.
            isMinifyEnabled = false
            isShrinkResources = false
            // 릴리스 키가 없으면(무료 간편 배포) 디버그 키로 서명해 설치 가능한 APK 를 만듭니다.
            signingConfig = if (file("release.keystore").exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        // BuildConfig.VERSION_CODE / VERSION_NAME (인앱 업데이트 비교에 사용)
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    lint {
        // 릴리스 빌드 시 무거운 lintVital 분석은 생략 (빌드 메모리 절약 · 배포 산출물에는 영향 없음)
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    // registerForActivityResult(ActivityResultContracts) 사용 시 Fragment 1.3.0 이상 필요 (릴리스 lint 오류 해결)
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-firestore-ktx")
    implementation("com.google.firebase:firebase-messaging-ktx")
    implementation("com.google.firebase:firebase-auth-ktx")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    // 촬영 사진 회전 보정(EXIF)용
    implementation("androidx.exifinterface:exifinterface:1.3.7")
}
