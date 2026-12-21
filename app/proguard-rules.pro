
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keepattributes Signature, InnerClasses, EnclosingMethod, AnnotationDefault, *Annotation*

# jaudiotagger resolves ID3v2 frame bodies reflectively by frame id; narrow from org.jaudiotagger.tag.**
-keep class org.jaudiotagger.tag.id3.framebody.** { *; }
-keep class org.jaudiotagger.tag.id3.ID3Tags { *; }
-dontwarn org.jaudiotagger.**

-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.sound.sampled.**
-dontwarn javax.swing.filechooser.FileFilter
-dontwarn javax.lang.model.**

# Media3 (media3-exoplayer, media3-ffmpeg-decoder), TagLib, Glance, and Gson 2.14.0 ship their own
# consumer ProGuard rules covering FfmpegAudioRenderer, FfmpegAudioDecoder, MidiRenderer, native
# methods, ActionCallback, and TypeToken. Keep only warnings for desktop-only transitive refs.
-dontwarn com.jsyn.**
-dontwarn com.softsynth.**

# Gson accesses fields & constructors on model classes without @SerializedName; allow R8 to shrink
# unused synthetic Kotlin methods (copy$default, componentN, unused getters).
-keepclassmembers class com.lostf1sh.pixelplayeross.data.model.** {
    <fields>;
    <init>(...);
}

-keep class com.lostf1sh.pixelplayeross.data.preferences.PreferenceBackupEntry { *; }
-keep class com.lostf1sh.pixelplayeross.data.backup.model.** { *; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.BackupSongMetadata { *; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.FavoriteBackupEntry { *; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.PlaylistsModuleHandler$PlaylistsBackupPayload { *; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.PlaylistsModuleHandler$PendingPlaylistRestore { *; }
-keep class com.lostf1sh.pixelplayeross.data.database.FavoritesEntity { *; }
-keep class com.lostf1sh.pixelplayeross.data.database.SongEngagementEntity { *; }
-keep class com.lostf1sh.pixelplayeross.data.database.LyricsEntity { *; }
-keep class com.lostf1sh.pixelplayeross.data.database.SearchHistoryEntity { *; }
-keep class com.lostf1sh.pixelplayeross.data.database.TransitionRuleEntity { *; }
-keep class com.lostf1sh.pixelplayeross.data.database.AudioBookmarkEntity { *; }

# Ktor CIO server is started programmatically via embeddedServer(CIO, ...); no config reflection.
-dontwarn io.ktor.**
-dontwarn kotlinx.coroutines.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn reactor.blockhound.**

-keep class com.atilika.kuromoji.** { *; }
-dontwarn com.atilika.kuromoji.**

-keep class net.sourceforge.pinyin4j.** { *; }
-dontwarn net.sourceforge.pinyin4j.**

-assumenosideeffects class timber.log.Timber {
    public static void v(...);
    public static void d(...);
    public static void i(...);
    public static timber.log.Timber$Tree tag(java.lang.String);
}
-assumenosideeffects class timber.log.Timber$Tree {
    public void v(...);
    public void d(...);
    public void i(...);
}
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
