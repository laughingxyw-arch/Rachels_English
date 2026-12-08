# Keep app entry points referenced by AndroidManifest / reflection.
-keep class com.rachelsenglish.practice.PracticeApplication { *; }
-keep class com.rachelsenglish.practice.MainActivity { *; }
-keep class com.rachelsenglish.practice.PracticePlaybackService { *; }

# Keep enum values used with valueOf() from SharedPreferences.
-keepclassmembers enum com.rachelsenglish.practice.PracticeLoop {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.rachelsenglish.practice.ReadingMode {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
