// What the harness needs from macOS: a view that is in no window, and numbers about this process.
#import <Cocoa/Cocoa.h>
#import <Metal/Metal.h>
#import <QuartzCore/QuartzCore.h>
#import <jni.h>
#import <mach/mach.h>
#import <objc/runtime.h>
#include <cstdio>
#include <dlfcn.h>
#include <execinfo.h>
#include <malloc/malloc.h>
#include <map>
#include <mutex>
#include <string>
#include <unistd.h>

#define PERF(type, name) extern "C" JNIEXPORT type JNICALL Java_com_pixel_player_desktop_perf_PerfNative_##name

// Every texture and buffer that the process makes, by size, for as long as it lives.

namespace {
std::mutex tracked_lock;
std::map<std::string, std::pair<int, size_t>> tracked;
bool prints_allocations = false;
IMP make_texture, make_buffer, make_buffer_with_bytes;
char tracked_key;
}  // namespace

@interface PerfTracked : NSObject
@end
@implementation PerfTracked {
  std::string _name;
  size_t _bytes;
}
- (instancetype)initWithName:(std::string)name bytes:(size_t)bytes {
  if ((self = [super init])) {
    _name = name;
    _bytes = bytes;
    std::lock_guard<std::mutex> guard(tracked_lock);
    auto &entry = tracked[name];
    entry.first++;
    entry.second += bytes;
  }
  return self;
}
- (void)dealloc {
  std::lock_guard<std::mutex> guard(tracked_lock);
  auto &entry = tracked[_name];
  entry.first--;
  entry.second -= _bytes;
}
@end

static void track(id<MTLResource> resource, const std::string &name) {
  if (resource == nil) return;
  size_t bytes = resource.allocatedSize;
  objc_setAssociatedObject(resource, &tracked_key, [[PerfTracked alloc] initWithName:name bytes:bytes], OBJC_ASSOCIATION_RETAIN);
  if (!prints_allocations || bytes < 256 * 1024) return;
  void *frames[24];
  int count = backtrace(frames, 24);
  fprintf(stderr, "ALLOC %zu %s", bytes, name.c_str());
  for (int i = 2; i < count; i++) {
    Dl_info info;
    if (dladdr(frames[i], &info) && info.dli_sname) fprintf(stderr, " < %.60s", info.dli_sname);
  }
  fprintf(stderr, "\n");
}

static id make_texture_tracked(id self, SEL selector, MTLTextureDescriptor *descriptor) {
  id texture = ((id(*)(id, SEL, MTLTextureDescriptor *))make_texture)(self, selector, descriptor);
  char name[128];
  snprintf(name, sizeof name, "texture %lux%lu format %lu mips %lu samples %lu storage %lu", descriptor.width, descriptor.height,
           (unsigned long)descriptor.pixelFormat, descriptor.mipmapLevelCount, descriptor.sampleCount, (unsigned long)descriptor.storageMode);
  track(texture, name);
  return texture;
}

static id make_buffer_tracked(id self, SEL selector, NSUInteger length, MTLResourceOptions options) {
  id buffer = ((id(*)(id, SEL, NSUInteger, MTLResourceOptions))make_buffer)(self, selector, length, options);
  track(buffer, "buffer " + std::to_string(length));
  return buffer;
}

static id make_buffer_with_bytes_tracked(id self, SEL selector, const void *bytes, NSUInteger length, MTLResourceOptions options) {
  id buffer = ((id(*)(id, SEL, const void *, NSUInteger, MTLResourceOptions))make_buffer_with_bytes)(self, selector, bytes, length, options);
  track(buffer, "buffer " + std::to_string(length));
  return buffer;
}

PERF(void, trackMetal)(JNIEnv *, jclass, jboolean prints) {
  prints_allocations = prints;
  Class device = object_getClass(MTLCreateSystemDefaultDevice());
  make_texture = method_setImplementation(class_getInstanceMethod(device, @selector(newTextureWithDescriptor:)), (IMP)make_texture_tracked);
  make_buffer = method_setImplementation(class_getInstanceMethod(device, @selector(newBufferWithLength:options:)), (IMP)make_buffer_tracked);
  make_buffer_with_bytes =
      method_setImplementation(class_getInstanceMethod(device, @selector(newBufferWithBytes:length:options:)), (IMP)make_buffer_with_bytes_tracked);
}

PERF(jstring, metalResources)(JNIEnv *env, jclass) {
  std::string text;
  std::lock_guard<std::mutex> guard(tracked_lock);
  for (auto &[name, entry] : tracked) {
    if (entry.first == 0 || entry.second < 64 * 1024) continue;
    char line[256];
    snprintf(line, sizeof line, "  %7.2f MB  %4d  %s\n", entry.second / 1048576.0, entry.first, name.c_str());
    text += line;
  }
  return env->NewStringUTF(text.c_str());
}

// Skia's own count of its cache, from the layout of GrDirectContext and GrResourceCache in skiko
// 0.156.1, as getResourceCacheLimit and insertResource use it. Skiko has no function for it.
PERF(jlong, skiaCacheBytes)(JNIEnv *, jclass, jlong context) {
  auto cache = *(const char *const *)((const char *)context + 0x80);
  return *(const jlong *)(cache + 0x78);
}

// The process.

/** Counts from the top like the view of Tao, or from the bottom with PERF_FLIPPED=no. */
@interface PerfView : NSView
@end
@implementation PerfView
- (BOOL)isFlipped {
  return getenv("PERF_FLIPPED") == nullptr;
}
@end

PERF(jlong, view)(JNIEnv *, jclass, jint width, jint height) {
  return (jlong)CFBridgingRetain([[PerfView alloc] initWithFrame:NSMakeRect(0, 0, width, height)]);
}

// A film of a part of the view, one picture after the other, with what Core Animation does in between.

namespace {
CARenderer *film_renderer;
id<MTLTexture> film_texture;
id<MTLCommandQueue> film_queue;
NSMutableData *film_pixels;
MTLRegion film_part;
int film_frames;
}  // namespace

/** The part is in pixels from the top left. */
PERF(void, startFilm)(JNIEnv *, jclass, jlong view, jint x, jint y, jint width, jint height) {
  CALayer *content = ((__bridge NSView *)(void *)view).layer;
  const CGFloat scale = content.contentsScale;
  const CGSize size = CGSizeMake(content.bounds.size.width * scale, content.bounds.size.height * scale);
  id<MTLDevice> device = MTLCreateSystemDefaultDevice();
  film_queue = [device newCommandQueue];
  MTLTextureDescriptor *descriptor = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
                                                                                       width:size.width
                                                                                      height:size.height
                                                                                   mipmapped:NO];
  descriptor.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
  descriptor.storageMode = MTLStorageModeShared;
  film_texture = [device newTextureWithDescriptor:descriptor];
  CGColorSpaceRef space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
  film_renderer = [CARenderer rendererWithMTLTexture:film_texture
                                             options:@{kCARendererColorSpace : (__bridge id)space, kCARendererMetalCommandQueue : film_queue}];
  CGColorSpaceRelease(space);
  film_pixels = [NSMutableData data];
  film_part = MTLRegionMake2D(x, size.height - y - height, width, height);
  film_frames = 0;
  [CATransaction begin];
  [CATransaction setDisableActions:YES];
  // The renderer counts a point as a pixel. What a window does with the layer has to go on, so that stays as it is.
  CALayer *screen = [CALayer layer];
  screen.anchorPoint = CGPointZero;
  screen.bounds = CGRectMake(0, 0, size.width, size.height);
  [screen addSublayer:content];
  film_renderer.layer = screen;
  film_renderer.bounds = screen.bounds;
  [CATransaction commit];
  [CATransaction flush];
}

/** Adds what is on the screen now. Returns how many pictures there are. */
PERF(jint, shoot)(JNIEnv *, jclass) {
  @autoreleasepool {
    CALayer *screen = film_renderer.layer, *content = screen.sublayers.firstObject;
    const CGFloat scale = content.contentsScale;
    // The top of a window stays where it is when its height changes, and this counts from the bottom.
    const CATransform3D enlarged = CATransform3DMakeScale(scale, scale, 1);
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    screen.sublayerTransform = CATransform3DTranslate(enlarged, 0, screen.bounds.size.height / scale - content.bounds.size.height, 0);
    [CATransaction commit];
    [CATransaction flush];
    MTLRenderPassDescriptor *clear = [MTLRenderPassDescriptor renderPassDescriptor];
    clear.colorAttachments[0].texture = film_texture;
    clear.colorAttachments[0].loadAction = MTLLoadActionClear;
    id<MTLCommandBuffer> first = [film_queue commandBuffer];
    [[first renderCommandEncoderWithDescriptor:clear] endEncoding];
    [first commit];
    [film_renderer beginFrameAtTime:CACurrentMediaTime() timeStamp:nullptr];
    [film_renderer addUpdateRect:film_renderer.bounds];
    [film_renderer render];
    [film_renderer endFrame];
    id<MTLCommandBuffer> commands = [film_queue commandBuffer];
    [commands commit];
    [commands waitUntilCompleted];
    const NSUInteger width = film_part.size.width, height = film_part.size.height, start = film_pixels.length;
    film_pixels.length = start + width * height * 4;
    for (NSUInteger row = 0; row < height; row++) {
      [film_texture getBytes:(char *)film_pixels.mutableBytes + start + (height - 1 - row) * width * 4
                 bytesPerRow:width * 4
                  fromRegion:MTLRegionMake2D(film_part.origin.x, film_part.origin.y + row, width, 1)
                 mipmapLevel:0];
    }
    return ++film_frames;
  }
}

/** All pictures of the film below each other. */
PERF(void, saveFilm)(JNIEnv *env, jclass, jstring path) {
  const NSUInteger width = film_part.size.width, height = film_part.size.height * film_frames;
  CGColorSpaceRef space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
  CGContextRef context = CGBitmapContextCreate(film_pixels.mutableBytes, width, height, 8, width * 4, space,
                                               (CGBitmapInfo)kCGImageAlphaNoneSkipFirst | kCGBitmapByteOrder32Little);
  CGImageRef image = CGBitmapContextCreateImage(context);
  const char *name = env->GetStringUTFChars(path, nullptr);
  NSData *png = [[[NSBitmapImageRep alloc] initWithCGImage:image] representationUsingType:NSBitmapImageFileTypePNG properties:@{}];
  [png writeToFile:@(name) atomically:YES];
  env->ReleaseStringUTFChars(path, name);
  CGImageRelease(image);
  CGContextRelease(context);
  CGColorSpaceRelease(space);
  film_renderer.layer = nil;
  film_renderer = nil;
  film_texture = nil;
  film_pixels = nil;
}

PERF(void, resize)(JNIEnv *, jclass, jlong view, jint width, jint height) {
  [CATransaction begin];
  [CATransaction setDisableActions:YES];
  [(__bridge NSView *)(void *)view setFrameSize:NSMakeSize(width, height)];
  [CATransaction commit];
}

/** What the window server would show of the view and the layers on it, as a PNG. Draws with Metal, so measure before. */
PERF(void, snapshot)(JNIEnv *env, jclass, jlong view, jstring path) {
  @autoreleasepool {
    CALayer *content = ((__bridge NSView *)(void *)view).layer;
    const CGFloat scale = content.contentsScale;
    fprintf(stderr, "flipped: geometry %d contents %d\n", content.geometryFlipped, content.contentsAreFlipped);
    const NSUInteger width = content.bounds.size.width * scale, height = content.bounds.size.height * scale;
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    id<MTLCommandQueue> queue = [device newCommandQueue];
    MTLTextureDescriptor *descriptor = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:MTLPixelFormatBGRA8Unorm
                                                                                         width:width
                                                                                        height:height
                                                                                     mipmapped:NO];
    descriptor.usage = MTLTextureUsageRenderTarget | MTLTextureUsageShaderRead;
    descriptor.storageMode = MTLStorageModeShared;
    id<MTLTexture> texture = [device newTextureWithDescriptor:descriptor];
    CGColorSpaceRef space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB);
    CARenderer *renderer = [CARenderer
        rendererWithMTLTexture:texture
                       options:@{kCARendererColorSpace : (__bridge id)space, kCARendererMetalCommandQueue : queue}];
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    CGPoint position = content.position, anchor = content.anchorPoint;
    content.anchorPoint = CGPointZero;
    content.position = CGPointZero;
    content.transform = CATransform3DMakeScale(scale, scale, 1);
    renderer.layer = content;
    renderer.bounds = CGRectMake(0, 0, width, height);
    [CATransaction commit];
    [CATransaction flush];
    // The first frames only take over the layers.
    for (int i = 0; i < 3; i++) {
      usleep(20000);
      [renderer beginFrameAtTime:CACurrentMediaTime() timeStamp:nullptr];
      [renderer addUpdateRect:renderer.bounds];
      [renderer render];
      [renderer endFrame];
    }
    id<MTLCommandBuffer> commands = [queue commandBuffer];
    [commands commit];
    [commands waitUntilCompleted];
    [CATransaction begin];
    [CATransaction setDisableActions:YES];
    content.anchorPoint = anchor;
    content.position = position;
    content.transform = CATransform3DIdentity;
    renderer.layer = nil;
    [CATransaction commit];
    NSMutableData *pixels = [NSMutableData dataWithLength:width * height * 4];
    // The renderer counts from the bottom.
    for (NSUInteger y = 0; y < height; y++) {
      [texture getBytes:(char *)pixels.mutableBytes + (height - 1 - y) * width * 4
            bytesPerRow:width * 4
             fromRegion:MTLRegionMake2D(0, y, width, 1)
            mipmapLevel:0];
    }
    CGContextRef context = CGBitmapContextCreate(pixels.mutableBytes, width, height, 8, width * 4, space,
                                                 (CGBitmapInfo)kCGImageAlphaNoneSkipFirst | kCGBitmapByteOrder32Little);
    CGImageRef image = CGBitmapContextCreateImage(context);
    const char *name = env->GetStringUTFChars(path, nullptr);
    NSData *png = [[[NSBitmapImageRep alloc] initWithCGImage:image] representationUsingType:NSBitmapImageFileTypePNG properties:@{}];
    [png writeToFile:@(name) atomically:YES];
    env->ReleaseStringUTFChars(path, name);
    CGImageRelease(image);
    CGContextRelease(context);
    CGColorSpaceRelease(space);
  }
}

PERF(jlong, relieve)(JNIEnv *, jclass) { return (jlong)malloc_zone_pressure_relief(nullptr, 0); }

PERF(void, runMainLoop)(JNIEnv *, jclass) {
  while (true) CFRunLoopRunInMode(kCFRunLoopDefaultMode, 1e9, false);
}

/** Footprint, its graphics part, its peak, and what the Metal device has given out. */
PERF(jlongArray, memory)(JNIEnv *env, jclass) {
  task_vm_info_data_t info;
  mach_msg_type_number_t count = TASK_VM_INFO_COUNT;
  task_info(mach_task_self(), TASK_VM_INFO, (task_info_t)&info, &count);
  static id<MTLDevice> device = MTLCreateSystemDefaultDevice();
  jlong values[] = {(jlong)info.phys_footprint, (jlong)info.ledger_tag_graphics_footprint, (jlong)info.ledger_phys_footprint_peak,
                    (jlong)device.currentAllocatedSize};
  jlongArray result = env->NewLongArray(4);
  env->SetLongArrayRegion(result, 0, 4, values);
  return result;
}

/** One line per thread that is alive: its name and the microseconds it ran. */
PERF(jstring, threads)(JNIEnv *env, jclass) {
  thread_act_array_t threads;
  mach_msg_type_number_t count;
  task_threads(mach_task_self(), &threads, &count);
  std::string text;
  for (mach_msg_type_number_t i = 0; i < count; i++) {
    thread_basic_info_data_t info;
    mach_msg_type_number_t size = THREAD_BASIC_INFO_COUNT;
    char name[64] = "";
    if (thread_info(threads[i], THREAD_BASIC_INFO, (thread_info_t)&info, &size) == KERN_SUCCESS) {
      if (pthread_t thread = pthread_from_mach_thread_np(threads[i])) pthread_getname_np(thread, name, sizeof name);
      long micros = (info.user_time.seconds + info.system_time.seconds) * 1000000L + info.user_time.microseconds + info.system_time.microseconds;
      text += std::to_string(threads[i]) + "\t" + name + "\t" + std::to_string(micros) + "\n";
    }
    mach_port_deallocate(mach_task_self(), threads[i]);
  }
  vm_deallocate(mach_task_self(), (vm_address_t)threads, count * sizeof(thread_act_t));
  return env->NewStringUTF(text.c_str());
}
