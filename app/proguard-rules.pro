
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keepattributes Signature, InnerClasses, EnclosingMethod, AnnotationDefault, *Annotation*

-keep class com.kyant.taglib.** { *; }

# JAudioTagger finds ID3v2 FrameBody* constructors via Class.forName in AbstractID3v2Frame and
# ID3v22Frame; keep only those constructors so R8 can shrink the rest.
-keep class org.jaudiotagger.tag.id3.framebody.FrameBody* {
    public <init>(...);
}
# ID3Tags.copyObject clones frame data through its copy constructor via reflection. Reading any
# ID3v2.2/v2.3 tag converts it to v2.4 and hits this, so these constructors must survive too.
-keep class org.jaudiotagger.tag.datatype.** {
    <init>(...);
}
# ChunkContainerReader creates the readers of a WMA header's chunks with Class.newInstance.
-keep class * implements org.jaudiotagger.audio.asf.io.ChunkReader { <init>(); }
# These two ask for their own package in a static initializer. R8 would move them to the default
# package, where getPackage() is null, and the first WAV or WMA file would end the library scan.
-keepnames class org.jaudiotagger.tag.wav.WavTag
-keepnames class org.jaudiotagger.audio.asf.data.FileHeader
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
-keepclassmembers class com.pixel.player.data.model.Playlist { <fields>; }
-keepclassmembers class com.pixel.player.data.model.TransitionSettings { <fields>; }
-keepclassmembers enum com.pixel.player.data.model.TransitionMode { <fields>; }
-keepclassmembers enum com.pixel.player.data.model.Curve { <fields>; }

# Gson reflects only on fields for backup models and exported Room entities; keeping
# fields lets R8 strip/inline unused getters, copy(), componentN(), and toString().
-keepclassmembers class com.pixel.player.data.preferences.PreferenceBackupEntry { <fields>; }
-keepclassmembers class com.pixel.player.data.backup.model.** { <fields>; }
-keepclassmembers class com.pixel.player.data.backup.module.BackupSongMetadata { <fields>; }
-keepclassmembers class com.pixel.player.data.backup.module.FavoriteBackupEntry { *; }
-keepclassmembers class com.pixel.player.data.backup.module.HiddenSongEntry { <fields>; }
-keepclassmembers class com.pixel.player.data.backup.module.PlaylistsModuleHandler$PendingPlaylistRestore { <fields>; }
-keepclassmembers class com.pixel.player.data.database.FavoritesEntity { <fields>; }
-keepclassmembers class com.pixel.player.data.database.SongEngagementEntity { <fields>; }
-keepclassmembers class com.pixel.player.data.database.LyricsEntity { <fields>; }
-keepclassmembers class com.pixel.player.data.database.SearchHistoryEntity { <fields>; }
-keepclassmembers class com.pixel.player.data.database.TransitionRuleEntity { <fields>; }
-keepclassmembers class com.pixel.player.data.database.AudioBookmarkEntity { <fields>; }

# Gson creates this without a constructor, so R8 believes no instance exists. Gson's own rules keep
# the @SerializedName fields only; R8 removed the unannotated cache field, turned the methods that
# read it into "throw null", and every online lyrics search failed.
-keepclassmembers class com.pixel.player.data.network.lyrics.LrcLibResponse { <fields>; }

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
-keep class com.pixel.player.data.equalizer.EqualizerNativeDsp {
    native <methods>;
}

# Kuromoji Core on-demand IPADIC tokenizer runtime classes.
-dontwarn com.atilika.kuromoji.**

# Pinyin4j loads /pinyindb/* via absolute classpath paths with no reflection in net.sourceforge.pinyin4j.
-dontwarn net.sourceforge.pinyin4j.**

# Glance creates action callbacks by reflection, and its own rule keeps only their names.
-keep class * extends androidx.glance.appwidget.action.ActionCallback { <init>(); }
# Glance finds placed widgets by class name. Without this R8 merges the widgets that look alike
# into one class, and Glance then draws all of them with the same layout.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget

# Removing a log call must also remove the tag() in front of it, or that tag ends up on the
# thread's next message. The keep hides from R8 that tag() returns its receiver; knowing it, R8
# would treat the result as unused before warnings and errors too and drop their tags.
-keep,allowshrinking,allowobfuscation class timber.log.Timber$Forest {
    public timber.log.Timber$Tree tag(java.lang.String);
}
-assumenosideeffects class timber.log.Timber$Forest {
    public timber.log.Timber$Tree tag(java.lang.String) return _NONNULL_;
}
-assumenosideeffects class timber.log.Timber {
    public static void v(...);
    public static void d(...);
    public static void i(...);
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
