# WorkManager stores worker class names across process restarts and package upgrades.
-keep class cat.rumb.wear.sync.** extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Stable enum names are part of saved profiles, Room records and lap transfers to mobile.
-keep enum cat.rumb.wear.data.** { *; }
-keep enum cat.rumb.app.data.tracks.LapKind { *; }
-keep enum cat.rumb.app.data.recording.LapMarkType { *; }
-keep enum cat.rumb.app.viewer.audio.AnnounceLang { *; }
