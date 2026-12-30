# 호남BP안전체크 ProGuard 규칙
# 현재 release 빌드는 isMinifyEnabled = false 로 난독화를 사용하지 않습니다.
# 나중에 minify 를 켜게 되면 Firestore 모델 매핑이 깨지지 않도록 아래 규칙을 유지하세요.
-keepclassmembers class com.namwon.safetycheck.data.** { *; }
-keep class com.google.firebase.** { *; }
