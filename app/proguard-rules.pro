# 호남안전ON ProGuard/R8 규칙
#
# - v1.0.2 릴리스 빌드는 isMinifyEnabled = false (R8 축소·난독화 끔) 로 빌드합니다.
#   (v1.0.1 에서 R8 을 처음 켠 뒤 로그인 직후 크래시가 보고되어, 확실히 안 튕기는 쪽을 택했습니다.
#    실제 크래시 원인은 MasterDashboardScreen 의 세로 스크롤 중첩이었지만, 검증되지 않은 다른 화면까지
#    R8 예외 가능성을 남기지 않기 위해 이번 버전에서는 축소를 끕니다.)
# - 아래 규칙은 나중에 isMinifyEnabled = true 로 다시 켤 때를 위한 보강된 keep 규칙입니다.

# ---- 앱 자체 클래스: 이름·멤버·리플렉션 정보 유지 ----
-keep class com.namwon.safetycheck.SafetyApp { *; }
-keep class com.namwon.safetycheck.MainActivity { *; }
-keep class com.namwon.safetycheck.data.** { *; }
-keep class com.namwon.safetycheck.service.** { *; }
-keep class com.namwon.safetycheck.util.** { *; }
-keep class com.namwon.safetycheck.ui.** { *; }
-keep enum com.namwon.safetycheck.data.Role { *; }

# ---- Android 컴포넌트(매니페스트에 선언된 클래스) ----
-keep public class * extends android.app.Application
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider

# ---- Kotlin 메타데이터·코루틴 ----
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,Exceptions,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }
-keep class kotlin.enums.** { *; }
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-keepclassmembers class **$WhenMappings { *; }
-keep class **$$ExternalSyntheticLambda* { *; }

# ---- Firebase (Firestore/Auth/Messaging) ----
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class com.google.android.recaptcha.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.recaptcha.**

# ---- Compose ----
-keep class androidx.compose.runtime.** { *; }
-keep class androidx.compose.ui.** { *; }
-dontwarn androidx.compose.**
