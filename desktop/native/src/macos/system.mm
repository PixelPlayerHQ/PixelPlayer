#import <AppKit/AppKit.h>
#import <UniformTypeIdentifiers/UniformTypeIdentifiers.h>
#include <jni.h>

// The few things the app asks macOS for that Nucleus has no function for.

#define SYSTEM(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_SystemBridge_##name

static NSString *text(JNIEnv *env, jbyteArray utf8) {
  const jsize length = env->GetArrayLength(utf8);
  NSMutableData *data = [NSMutableData dataWithLength:static_cast<NSUInteger>(length)];
  env->GetByteArrayRegion(utf8, 0, length, static_cast<jbyte *>(data.mutableBytes));
  return [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
}

static jbyteArray bytes(JNIEnv *env, NSString *text) {
  NSData *utf8 = [text dataUsingEncoding:NSUTF8StringEncoding];
  const jsize size = static_cast<jsize>(utf8.length);
  jbyteArray result = env->NewByteArray(size);
  if (result) env->SetByteArrayRegion(result, 0, size, static_cast<const jbyte *>(utf8.bytes));
  return result;
}

/** The path chosen in the dialog that [make] prepares with [text], or null. */
static jbyteArray pathFrom(JNIEnv *env, NSString *text, NSSavePanel *(^make)(NSString *text)) {
  __block NSString *path = nil;
  dispatch_sync(dispatch_get_main_queue(), ^{
    NSSavePanel *panel = make(text);
    if ([panel runModal] == NSModalResponseOK) path = panel.URL.path;
  });
  return path ? bytes(env, path) : nullptr;
}

static NSArray<UTType *> *playlistTypes(NSArray<NSString *> *extensions) {
  NSMutableArray<UTType *> *types = [NSMutableArray new];
  for (NSString *extension in extensions) {
    UTType *type = [UTType typeWithFilenameExtension:extension];
    if (type) [types addObject:type];
  }
  return types;
}

extern "C" {

/** "Reduce motion" in the accessibility settings. */
SYSTEM(jboolean, isMotionReduced)(JNIEnv *, jclass) { return NSWorkspace.sharedWorkspace.accessibilityDisplayShouldReduceMotion; }

/** What the Dock shows for a process that is not in a bundle. */
SYSTEM(void, setIcon)(JNIEnv *env, jclass, jbyteArray path) {
  NSString *file = text(env, path);
  dispatch_async(dispatch_get_main_queue(), ^{
    NSImage *icon = [[NSImage alloc] initWithContentsOfFile:file];
    if (icon) NSApplication.sharedApplication.applicationIconImage = icon;
  });
}

/** The three commands of the app menu: 0 hides this app, 1 all others, 2 shows all again. */
SYSTEM(void, hide)(JNIEnv *, jclass, jint what) {
  dispatch_async(dispatch_get_main_queue(), ^{
    NSApplication *app = NSApplication.sharedApplication;
    switch (what) {
      case 0: [app hide:nil]; break;
      case 1: [app hideOtherApplications:nil]; break;
      default: [app unhideAllApplications:nil]; break;
    }
  });
}

/** The languages for this app in the order of the system settings, one in each line. */
SYSTEM(jbyteArray, languages)(JNIEnv *env, jclass) { return bytes(env, [NSLocale.preferredLanguages componentsJoinedByString:@"\n"]); }

/** The time of day at [ms] since 1970 in [language], with 12 or 24 hours as the system shows it and the figures of the app. */
SYSTEM(jbyteArray, timeOfDay)(JNIEnv *env, jclass, jlong ms, jbyteArray language) {
  NSString *hours = [NSDateFormatter dateFormatFromTemplate:@"j" options:0 locale:NSLocale.currentLocale];
  NSDateFormatter *formatter = [NSDateFormatter new];
  formatter.locale = [NSLocale localeWithLocaleIdentifier:[text(env, language) stringByAppendingString:@"@numbers=latn"]];
  [formatter setLocalizedDateFormatFromTemplate:[hours containsString:@"a"] ? @"hmm" : @"Hmm"];
  return bytes(env, [formatter stringFromDate:[NSDate dateWithTimeIntervalSince1970:static_cast<double>(ms) / 1000]]);
}

/** The system's dialog for one folder, with [message] above it. Null when it was cancelled. Not on the main thread, which shows it. */
SYSTEM(jbyteArray, chooseFolder)(JNIEnv *env, jclass, jbyteArray message) {
  return pathFrom(env, text(env, message), ^(NSString *text) {
    NSOpenPanel *panel = [NSOpenPanel new];
    panel.canChooseFiles = NO;
    panel.canChooseDirectories = YES;
    panel.canCreateDirectories = YES;
    panel.message = text;
    return panel;
  });
}

/** The same for one M3U file. */
SYSTEM(jbyteArray, choosePlaylist)(JNIEnv *env, jclass, jbyteArray message) {
  return pathFrom(env, text(env, message), ^(NSString *text) {
    NSOpenPanel *panel = [NSOpenPanel new];
    panel.allowedContentTypes = playlistTypes(@[ @"m3u8", @"m3u" ]);
    panel.message = text;
    return panel;
  });
}

/** The same for where to save one that is called [name] at first. The dialog asks before it replaces a file. */
SYSTEM(jbyteArray, choosePlaylistTarget)(JNIEnv *env, jclass, jbyteArray name) {
  return pathFrom(env, text(env, name), ^(NSString *text) {
    NSSavePanel *panel = [NSSavePanel savePanel];
    panel.allowedContentTypes = playlistTypes(@[ @"m3u8" ]);
    panel.extensionHidden = NO;
    panel.nameFieldStringValue = text;
    return panel;
  });
}

}  // extern "C"
