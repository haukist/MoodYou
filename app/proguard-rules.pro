# Mood You R8 rules.
#
# AndroidX (Room, WorkManager, Glance, DataStore, Biometric) and kotlinx.serialization ship their
# own consumer rules. The rules below only cover classes this app instantiates by name at runtime
# that are not referenced from the manifest.

# Glance instantiates ActionCallback implementations by class name from the widget's PendingIntent.
-keep class io.github.haukist.moodyou.** implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}

# WorkManager instantiates workers reflectively from the persisted class name. Keep them (even if
# no longer referenced from code) so work enqueued by an earlier version still resolves after an
# app update.
-keep class io.github.haukist.moodyou.** extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Enum names are persisted in DataStore / backups and parsed back with enumValueOf.
-keepclassmembers enum io.github.haukist.moodyou.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep source file and line info for readable crash stack traces, but hide the original file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
