
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keepattributes Signature, InnerClasses, EnclosingMethod, AnnotationDefault, *Annotation*

-keep class com.kyant.taglib.** { *; }

# JAudioTagger only reflects on ID3v2 FrameBody* constructors via Class.forName in
# AbstractID3v2Frame and ID3v22Frame; keep only those constructors so R8 can shrink the rest.
-keep class org.jaudiotagger.tag.id3.framebody.FrameBody* {
    public <init>(...);
}
# ID3Tags.copyObject clones frame data through its copy constructor via reflection. Reading any
# ID3v2.2/v2.3 tag converts it to v2.4 and hits this, so these constructors must survive too.
-keep class org.jaudiotagger.tag.datatype.** {
    <init>(...);
}
-dontwarn org.jaudiotagger.**

-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.sound.sampled.**
-dontwarn javax.swing.filechooser.FileFilter
-dontwarn javax.lang.model.**

# Media3 FFmpeg/MIDI consumer rules are bundled by media3-exoplayer, media3-extractor,
# and media3-ffmpeg-decoder. JSyn desktop reflection (JavaSound/PortAudio) is unused on Android.
-dontwarn com.jsyn.**
-dontwarn com.softsynth.**

# Only Playlist and TransitionSettings (plus its enums) in data.model are serialized by Gson
# (PlaylistsModuleHandler & TransitionsModuleHandler); other data.model types use
# kotlinx.serialization or stay in-memory, so R8 can shrink/optimize their fields freely.
-keepclassmembers class com.lostf1sh.pixelplayeross.data.model.Playlist { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.model.TransitionSettings { <fields>; }
-keepclassmembers enum com.lostf1sh.pixelplayeross.data.model.TransitionMode { <fields>; }
-keepclassmembers enum com.lostf1sh.pixelplayeross.data.model.Curve { <fields>; }

# Gson reflects only on fields for backup models and exported Room entities; keeping
# fields lets R8 strip/inline unused getters, copy(), componentN(), and toString().
-keepclassmembers class com.lostf1sh.pixelplayeross.data.preferences.PreferenceBackupEntry { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.model.** { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.BackupSongMetadata { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.FavoriteBackupEntry { *; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.PlaylistsModuleHandler$PlaylistsBackupPayload { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.backup.module.PlaylistsModuleHandler$PendingPlaylistRestore { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.database.FavoritesEntity { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.database.SongEngagementEntity { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.database.LyricsEntity { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.database.SearchHistoryEntity { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.database.TransitionRuleEntity { <fields>; }
-keepclassmembers class com.lostf1sh.pixelplayeross.data.database.AudioBookmarkEntity { <fields>; }

# Ktor CIO has no reflection; ktor-server-core only loads ConfigLoader and
# ModuleParametersInjector via ServiceLoader.
-keep class * implements io.ktor.server.config.ConfigLoader { <init>(); }
-keep class * implements io.ktor.server.application.ModuleParametersInjector { <init>(); }
-dontwarn io.ktor.**
-dontwarn kotlinx.coroutines.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn reactor.blockhound.**

# Native ARM64 NEON Equalizer DSP JNI entry points.
-keep class com.lostf1sh.pixelplayeross.data.equalizer.EqualizerNativeDsp {
    native <methods>;
}

# Kuromoji Core on-demand IPADIC tokenizer runtime classes.
-dontwarn com.atilika.kuromoji.**

# Pinyin4j loads /pinyindb/* via absolute classpath paths with no reflection in net.sourceforge.pinyin4j.
-dontwarn net.sourceforge.pinyin4j.**

# Glance ActionCallback subclasses are kept by androidx.glance:glance-appwidget's consumer rules.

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
