#import <AppKit/AppKit.h>
#include <jni.h>

// The few things the app asks macOS for that Nucleus has no function for.

#define SYSTEM(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_SystemBridge_##name

extern "C" {

/** "Reduce motion" in the accessibility settings. */
SYSTEM(jboolean, isMotionReduced)(JNIEnv *, jclass) { return NSWorkspace.sharedWorkspace.accessibilityDisplayShouldReduceMotion; }

/** The system's dialog for one folder, with [message] above it. Null when it was cancelled. Not on the main thread, which shows it. */
SYSTEM(jbyteArray, chooseFolder)(JNIEnv *env, jclass, jbyteArray message) {
  const jsize length = env->GetArrayLength(message);
  NSMutableData *utf8 = [NSMutableData dataWithLength:static_cast<NSUInteger>(length)];
  env->GetByteArrayRegion(message, 0, length, static_cast<jbyte *>(utf8.mutableBytes));
  NSString *text = [[NSString alloc] initWithData:utf8 encoding:NSUTF8StringEncoding];
  __block NSData *path = nil;
  dispatch_sync(dispatch_get_main_queue(), ^{
    NSOpenPanel *panel = [NSOpenPanel new];
    panel.canChooseFiles = NO;
    panel.canChooseDirectories = YES;
    panel.canCreateDirectories = YES;
    panel.message = text;
    if ([panel runModal] == NSModalResponseOK) path = [panel.URL.path dataUsingEncoding:NSUTF8StringEncoding];
  });
  if (path == nil) return nullptr;
  const jsize size = static_cast<jsize>(path.length);
  jbyteArray result = env->NewByteArray(size);
  if (result) env->SetByteArrayRegion(result, 0, size, static_cast<const jbyte *>(path.bytes));
  return result;
}

}  // extern "C"
