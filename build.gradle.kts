// 호남BP안전체크 - 루트 Gradle 설정
// 플러그인 버전만 선언하고 실제 적용은 app/build.gradle.kts 에서 합니다.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("com.google.gms.google-services") version "4.4.2" apply false
}
