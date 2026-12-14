# R8 保留规则（release 构建）。
# 骨架阶段只有 Room / Hilt / Compose 三项，随数据层与界面层落地逐项补充。

# ---------------------------------------------------------------- Room
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# ---------------------------------------------------------------- Hilt / Dagger
-keep,allowobfuscation @interface dagger.hilt.android.qualifiers.**
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-dontwarn dagger.hilt.**

# ---------------------------------------------------------------- kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.workspace.timetable.** {
    *** Companion;
}
-keepclasseswithmembers class com.workspace.timetable.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---------------------------------------------------------------- 崩溃日志可读
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------- 无害告警
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlinx.coroutines.debug.**
