# 호남안전ON ProGuard/R8 규칙 (릴리스 빌드: isMinifyEnabled = true)
#
# - 앱 데이터 모델·Compose 화면·Firebase/Compose 가 런타임에 name·annotation·signature 를
#   참조하므로 필요한 것만 보존하고, 나머지는 R8 이 축소·난독화합니다.
# - 디버그 빌드는 minify 를 적용하지 않습니다.

# 앱 자체 클래스(모델·리포지토리·화면)는 이름과 멤버를 유지
-keep class com.namwon.safetycheck.data.** { *; }
-keep class com.namwon.safetycheck.service.** { *; }
-keep class com.namwon.safetycheck.util.** { *; }
-keep class com.namwon.safetycheck.ui.** { *; }
-keep class com.namwon.safetycheck.MainActivity { *; }

# Android 컴포넌트(매니페스트에 선언된 클래스)는 이름 유지
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider

# Firebase (Firestore/Auth/Messaging) 리플렉션 보호
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# 어노테이션·제네릭 시그니처·inner class 메타데이터 유지
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,Exceptions

# Kotlin 코루틴 내부 클래스
-dontwarn kotlinx.coroutines.**
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
