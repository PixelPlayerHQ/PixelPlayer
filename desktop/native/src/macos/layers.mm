#import <AppKit/NSView.h>
#import <QuartzCore/QuartzCore.h>
#include <jni.h>

#include <vector>

// Layers over the content of a window that the window server moves by itself. Everything here is in
// pixels from the top left corner of the parent, and runs on the main thread.

#define LAYERS(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_ui_components_LayerBridge_##name

static CALayer *layerOf(jlong handle) { return (__bridge CALayer *)reinterpret_cast<void *>(handle); }

static void move(CALayer *layer, NSString *key, double from, double to, double seconds, double elapsed, bool repeats) {
  CABasicAnimation *animation = [CABasicAnimation animationWithKeyPath:key];
  animation.fromValue = @(from);
  animation.toValue = @(to);
  animation.duration = seconds;
  // From now on and not from the first time that it is drawn, which may be later.
  animation.beginTime = [layer convertTime:CACurrentMediaTime() fromLayer:nil] - elapsed;
  animation.timingFunction = [CAMediaTimingFunction functionWithName:kCAMediaTimingFunctionLinear];
  if (repeats) animation.repeatCount = HUGE_VALF;
  // At the end it stays there until the layer is placed anew.
  animation.removedOnCompletion = NO;
  animation.fillMode = kCAFillModeForwards;
  // As often as the window would draw it, also on a faster screen.
  animation.preferredFrameRateRange = CAFrameRateRangeMake(30, 60, 60);
  [layer addAnimation:animation forKey:key];
}

extern "C" {

/** Everything up to commit becomes visible at once. */
LAYERS(void, begin)(JNIEnv *, jclass) {
  [CATransaction begin];
  [CATransaction setDisableActions:YES];
}

LAYERS(void, commit)(JNIEnv *, jclass) { [CATransaction commit]; }

/** An invisible layer over what [view] draws. Goes away with remove. */
LAYERS(jlong, attach)(JNIEnv *, jclass, jlong view, jfloat scale) {
  CALayer *content = ((__bridge NSView *)reinterpret_cast<void *>(view)).layer;
  if (content == nil) return 0;
  CALayer *root = [CALayer layer];
  root.anchorPoint = CGPointZero;
  root.contentsScale = scale;
  root.masksToBounds = YES;
  root.hidden = YES;
  // Top down inside, whichever way the view counts.
  root.geometryFlipped = !content.contentsAreFlipped;
  [content addSublayer:root];
  return reinterpret_cast<jlong>(CFBridgingRetain(root));
}

/** At once. By itself Core Animation fades a layer out that goes, without the animations of what is in it. */
LAYERS(void, remove)(JNIEnv *, jclass, jlong root) {
  CALayer *layer = CFBridgingRelease(reinterpret_cast<void *>(root));
  [CATransaction begin];
  [CATransaction setDisableActions:YES];
  [layer removeFromSuperlayer];
  [CATransaction commit];
}

LAYERS(void, show)(JNIEnv *, jclass, jlong root, jfloat x, jfloat y, jfloat width, jfloat height) {
  CALayer *layer = layerOf(root), *content = layer.superlayer;
  const CGFloat scale = layer.contentsScale;
  const CGFloat top = y / scale, rows = height / scale;
  layer.position = CGPointMake(x / scale, content.contentsAreFlipped ? top : content.bounds.size.height - top - rows);
  layer.bounds = CGRectMake(0, 0, width / scale, rows);
  layer.hidden = NO;
}

/** A layer in [parent], which owns it. */
LAYERS(jlong, add)(JNIEnv *, jclass, jlong parent, jboolean clips) {
  CALayer *layer = [CALayer layer];
  layer.anchorPoint = CGPointZero;
  layer.contentsScale = layerOf(parent).contentsScale;
  layer.masksToBounds = clips;
  [layerOf(parent) addSublayer:layer];
  return reinterpret_cast<jlong>((__bridge void *)layer);
}

/** [pixels] are premultiplied BGRA in sRGB, like those of the window. Unless [cap] is 0, only the column after so many pixels stretches. */
LAYERS(void, setImage)(JNIEnv *env, jclass, jlong handle, jbyteArray pixels, jint width, jint height, jint cap) {
  const jsize size = env->GetArrayLength(pixels);
  CFMutableDataRef data = CFDataCreateMutable(nullptr, size);
  CFDataSetLength(data, size);
  env->GetByteArrayRegion(pixels, 0, size, reinterpret_cast<jbyte *>(CFDataGetMutableBytePtr(data)));
  CGDataProviderRef provider = CGDataProviderCreateWithCFData(data);
  CGColorSpaceRef space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
  const CGBitmapInfo format = static_cast<CGBitmapInfo>(kCGImageAlphaPremultipliedFirst) | kCGBitmapByteOrder32Little;
  CGImageRef image = CGImageCreate(width, height, 8, 32, width * 4, space, format, provider, nullptr, false, kCGRenderingIntentDefault);
  CALayer *layer = layerOf(handle);
  layer.contents = (__bridge id)image;
  layer.contentsCenter = cap > 0 ? CGRectMake(double(cap) / width, 0, 1.0 / width, 1) : CGRectMake(0, 0, 1, 1);
  CGImageRelease(image);
  CGColorSpaceRelease(space);
  CGDataProviderRelease(provider);
  CFRelease(data);
}

/**
 * Moves and stretches a layer evenly from [x] and [width] to [toX] and [toWidth] within [seconds].
 * If it [repeats], that goes on forever and began [elapsed] seconds ago.
 */
LAYERS(void, place)
(JNIEnv *, jclass, jlong handle, jfloat x, jfloat y, jfloat width, jfloat height, jfloat toX, jfloat toWidth, jdouble seconds,
 jdouble elapsed, jboolean repeats) {
  CALayer *layer = layerOf(handle);
  const CGFloat scale = layer.contentsScale;
  [layer removeAllAnimations];
  // Where it is now, not where it goes: without its animation it must not look like the end of the song.
  layer.position = CGPointMake(x / scale, y / scale);
  layer.bounds = CGRectMake(0, 0, width / scale, height / scale);
  if (seconds <= 0) return;
  if (toX != x) move(layer, @"position.x", x / scale, toX / scale, seconds, elapsed, repeats);
  if (toWidth != width) move(layer, @"bounds.size.width", width / scale, toWidth / scale, seconds, elapsed, repeats);
}

/**
 * Lets a layer that clips end softly at both sides, over [edge] of its width. What is at its start is
 * shown with the [alphas] at [times], 0 to 1, of the next [seconds], and stays at the last of them.
 */
LAYERS(void, fadeEdges)
(JNIEnv *env, jclass, jlong handle, jfloat edge, jboolean fromRight, jfloatArray times, jfloatArray alphas, jdouble seconds) {
  CALayer *layer = layerOf(handle);
  CAGradientLayer *mask = (CAGradientLayer *)layer.mask;
  if (mask == nil) {
    mask = [CAGradientLayer layer];
    mask.anchorPoint = CGPointZero;
    layer.mask = mask;
  }
  mask.bounds = layer.bounds;
  mask.startPoint = CGPointMake(fromRight ? 1 : 0, 0.5);
  mask.endPoint = CGPointMake(fromRight ? 0 : 1, 0.5);
  mask.locations = @[ @0, @(edge), @(1 - edge), @1 ];
  [mask removeAllAnimations];
  const jsize count = env->GetArrayLength(times);
  std::vector<jfloat> at(count), alpha(count);
  env->GetFloatArrayRegion(times, 0, count, at.data());
  env->GetFloatArrayRegion(alphas, 0, count, alpha.data());
  NSMutableArray *colors = [NSMutableArray array], *keyTimes = [NSMutableArray array];
  id opaque = (__bridge id)CGColorGetConstantColor(kCGColorBlack), clear = (__bridge id)CGColorGetConstantColor(kCGColorClear);
  for (jsize i = 0; i < count; i++) {
    CGColorRef start = CGColorCreateCopyWithAlpha(CGColorGetConstantColor(kCGColorBlack), alpha[i]);
    [colors addObject:@[ (__bridge id)start, opaque, opaque, clear ]];
    [keyTimes addObject:@(at[i])];
    CGColorRelease(start);
  }
  mask.colors = colors.firstObject;
  if (seconds <= 0) return;
  CAKeyframeAnimation *animation = [CAKeyframeAnimation animationWithKeyPath:@"colors"];
  animation.values = colors;
  animation.keyTimes = keyTimes;
  animation.duration = seconds;
  animation.removedOnCompletion = NO;
  animation.fillMode = kCAFillModeForwards;
  animation.preferredFrameRateRange = CAFrameRateRangeMake(30, 60, 60);
  [mask addAnimation:animation forKey:@"colors"];
}

}  // extern "C"
