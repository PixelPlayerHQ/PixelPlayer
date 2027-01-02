#import <IOSurface/IOSurface.h>
#import <Metal/Metal.h>
#import <QuartzCore/QuartzCore.h>
#import <objc/runtime.h>
#include <jni.h>
#include <malloc/malloc.h>

#include <atomic>
#include <cstring>
#include <ctime>

// Keeps the memory down that Metal takes for a window of Skia and Nucleus. Neither has a setting for
// any of this, so it changes the methods of Metal that they call.
//
// 1. Uploads without a blit encoder. The first blit of a process makes the graphics driver hold
//    105 MB until a second after the last one (M5 Max), on top of 136 MB for render passes, which a
//    window can't do without. Skia blits every new picture and glyph into its textures. Here a render
//    pass does the same, in the same place in the command buffer and bit for bit.
// 2. Two drawables instead of three, 42 MB each in a window that fills a large screen. Only while the
//    window changes its size there are three: Nucleus then draws in the turn of the run loop that
//    would hand the second one back, and waits for it for a second.
// 3. At rest the window server needs only the one on the screen, so the other one gives its memory back.
//    Nucleus paints a whole new frame after a second without one, so it misses nothing that was in there.

#define GRAPHICS(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_Graphics_##name

namespace {

/** Longer than the second after which Nucleus no longer trusts what is in a drawable. */
constexpr int64_t kRestNanos = 1200 * NSEC_PER_MSEC;

/** So much more than after the last garbage collection makes the next one worth it. */
constexpr size_t kGarbageBytes = 8 << 20;

IMP new_texture, blit_encoder, next_drawable;
id<MTLRenderPipelineState> copy_words, fill_words, copy_bgra, copy_rgba, copy_r, halve_bgra, halve_rgba, halve_r;
id<MTLSamplerState> linear;

dispatch_semaphore_t has_garbage = dispatch_semaphore_create(0);
std::atomic<size_t> bytes_without_garbage;

size_t bytes_in_use() {
  malloc_statistics_t heap;
  malloc_zone_statistics(nullptr, &heap);
  return heap.size_in_use;
}

NSString *const kShaders = @R"(
#include <metal_stdlib>
using namespace metal;

vertex float4 cover(uint i [[vertex_id]]) { return float4(i == 1 ? 3 : -1, i == 2 ? 3 : -1, 0, 1); }

vertex void copy_words(uint i [[vertex_id]], const device uint *from [[buffer(0)]], device uint *to [[buffer(1)]]) { to[i] = from[i]; }
vertex void fill_words(uint i [[vertex_id]], constant uint &word [[buffer(0)]], device uint *to [[buffer(1)]]) { to[i] = word; }

struct Source { ulong offset; uint row_bytes; uint x; uint y; };

fragment float4 copy4(float4 at [[position]], const device uchar *bytes [[buffer(0)]], constant Source &from [[buffer(1)]],
                      constant bool &is_bgra [[buffer(2)]]) {
  const device uchar *p = bytes + from.offset + (uint(at.y) - from.y) * ulong(from.row_bytes) + (uint(at.x) - from.x) * 4;
  const float4 color = float4(p[0], p[1], p[2], p[3]) / 255;
  return is_bgra ? color.bgra : color;
}

fragment float4 copy1(float4 at [[position]], const device uchar *bytes [[buffer(0)]], constant Source &from [[buffer(1)]]) {
  return float4(bytes[from.offset + (uint(at.y) - from.y) * ulong(from.row_bytes) + (uint(at.x) - from.x)] / 255.0, 0, 0, 1);
}

fragment float4 halve(float4 at [[position]], texture2d<float> larger [[texture(0)]], sampler linear [[sampler(0)]],
                      constant float2 &size [[buffer(0)]]) {
  return larger.sample(linear, at.xy / size);
}
)";

struct Source {
  uint64_t offset;
  uint32_t row_bytes, x, y;
};

id<MTLRenderPipelineState> pipeline(id<MTLLibrary> library, NSString *fragment, MTLPixelFormat format) {
  MTLRenderPipelineDescriptor *descriptor = [MTLRenderPipelineDescriptor new];
  descriptor.vertexFunction = [library newFunctionWithName:@"cover"];
  descriptor.fragmentFunction = [library newFunctionWithName:fragment];
  descriptor.colorAttachments[0].pixelFormat = format;
  return [library.device newRenderPipelineStateWithDescriptor:descriptor error:nil];
}

/** Draws nothing: its vertex function writes to a buffer. */
id<MTLRenderPipelineState> buffer_pipeline(id<MTLLibrary> library, NSString *vertex) {
  MTLRenderPipelineDescriptor *descriptor = [MTLRenderPipelineDescriptor new];
  descriptor.vertexFunction = [library newFunctionWithName:vertex];
  descriptor.rasterizationEnabled = NO;
  return [library.device newRenderPipelineStateWithDescriptor:descriptor error:nil];
}

id<MTLRenderPipelineState> copy_pipeline(MTLPixelFormat format) {
  return format == MTLPixelFormatBGRA8Unorm ? copy_bgra : format == MTLPixelFormatRGBA8Unorm ? copy_rgba : format == MTLPixelFormatR8Unorm ? copy_r : nil;
}

id<MTLRenderPipelineState> halve_pipeline(MTLPixelFormat format) {
  return format == MTLPixelFormatBGRA8Unorm ? halve_bgra : format == MTLPixelFormatRGBA8Unorm ? halve_rgba : format == MTLPixelFormatR8Unorm ? halve_r : nil;
}

/** One picture that a pass can draw into. Arrays, cubes and volumes are left to Metal. */
bool is_picture(id<MTLTexture> texture) { return texture.textureType == MTLTextureType2D && texture.usage & MTLTextureUsageRenderTarget; }

/** What Metal asks of copies between buffers on a Mac, and what a word at a time can do. */
bool is_whole_words(NSUInteger from, NSUInteger to, NSUInteger size) { return (from | to | size) % 4 == 0 && size > 0; }

}  // namespace

/**
 * Takes the place of a blit encoder. What Skia does for each picture becomes a render pass in the
 * same place among the commands, everything else goes to a real blit encoder.
 */
@interface PixelPlayerUploads : NSObject
@end

@implementation PixelPlayerUploads {
  id<MTLCommandBuffer> _commands;
  id<MTLBlitCommandEncoder> _blit;
}

- (instancetype)initWithCommands:(id<MTLCommandBuffer>)commands {
  if ((self = [super init])) _commands = commands;
  return self;
}

- (id<MTLBlitCommandEncoder>)blit {
  if (_blit == nil) _blit = reinterpret_cast<id (*)(id, SEL)>(blit_encoder)(_commands, @selector(blitCommandEncoder));
  return _blit;
}

- (void)endEncoding {
  [_blit endEncoding];
  _blit = nil;
}

- (id)forwardingTargetForSelector:(SEL)selector {
  return self.blit;
}

- (BOOL)respondsToSelector:(SEL)selector {
  return [super respondsToSelector:selector] || [self.blit respondsToSelector:selector];
}

/** A pass over one level of [texture], which keeps what it doesn't draw unless [replaces]. */
- (id<MTLRenderCommandEncoder>)passTo:(id<MTLTexture>)texture slice:(NSUInteger)slice level:(NSUInteger)level replaces:(bool)replaces {
  [self endEncoding];
  MTLRenderPassDescriptor *pass = [MTLRenderPassDescriptor renderPassDescriptor];
  MTLRenderPassColorAttachmentDescriptor *target = pass.colorAttachments[0];
  target.texture = texture;
  target.slice = slice;
  target.level = level;
  target.loadAction = replaces ? MTLLoadActionDontCare : MTLLoadActionLoad;
  target.storeAction = MTLStoreActionStore;
  return [_commands renderCommandEncoderWithDescriptor:pass];
}

- (void)copyFromBuffer:(id<MTLBuffer>)buffer
           sourceOffset:(NSUInteger)offset
      sourceBytesPerRow:(NSUInteger)rowBytes
    sourceBytesPerImage:(NSUInteger)imageBytes
             sourceSize:(MTLSize)size
              toTexture:(id<MTLTexture>)texture
       destinationSlice:(NSUInteger)slice
       destinationLevel:(NSUInteger)level
      destinationOrigin:(MTLOrigin)origin {
  id<MTLRenderPipelineState> pipeline = copy_pipeline(texture.pixelFormat);
  if (pipeline == nil || !is_picture(texture)) {
    [self.blit copyFromBuffer:buffer
                 sourceOffset:offset
            sourceBytesPerRow:rowBytes
          sourceBytesPerImage:imageBytes
                   sourceSize:size
                    toTexture:texture
             destinationSlice:slice
             destinationLevel:level
            destinationOrigin:origin];
    return;
  }
  const NSUInteger width = MAX(texture.width >> level, 1), height = MAX(texture.height >> level, 1);
  id<MTLRenderCommandEncoder> pass = [self passTo:texture slice:slice level:level replaces:size.width == width && size.height == height];
  const Source source = {offset, static_cast<uint32_t>(rowBytes), static_cast<uint32_t>(origin.x), static_cast<uint32_t>(origin.y)};
  const bool is_bgra = texture.pixelFormat == MTLPixelFormatBGRA8Unorm;
  [pass setRenderPipelineState:pipeline];
  [pass setScissorRect:{origin.x, origin.y, size.width, size.height}];
  [pass setFragmentBuffer:buffer offset:0 atIndex:0];
  [pass setFragmentBytes:&source length:sizeof source atIndex:1];
  [pass setFragmentBytes:&is_bgra length:sizeof is_bgra atIndex:2];
  [pass drawPrimitives:MTLPrimitiveTypeTriangle vertexStart:0 vertexCount:3];
  [pass endEncoding];
}

- (void)generateMipmapsForTexture:(id<MTLTexture>)texture {
  id<MTLRenderPipelineState> pipeline = halve_pipeline(texture.pixelFormat);
  if (pipeline == nil || !is_picture(texture)) {
    [self.blit generateMipmapsForTexture:texture];
    return;
  }
  for (NSUInteger level = 1; level < texture.mipmapLevelCount; level++) {
    id<MTLTexture> larger = [texture newTextureViewWithPixelFormat:texture.pixelFormat
                                                       textureType:MTLTextureType2D
                                                            levels:NSMakeRange(level - 1, 1)
                                                            slices:NSMakeRange(0, 1)];
    id<MTLRenderCommandEncoder> pass = [self passTo:texture slice:0 level:level replaces:true];
    const float size[] = {static_cast<float>(MAX(texture.width >> level, 1)), static_cast<float>(MAX(texture.height >> level, 1))};
    [pass setRenderPipelineState:pipeline];
    [pass setFragmentTexture:larger atIndex:0];
    [pass setFragmentSamplerState:linear atIndex:0];
    [pass setFragmentBytes:size length:sizeof size atIndex:0];
    [pass drawPrimitives:MTLPrimitiveTypeTriangle vertexStart:0 vertexCount:3];
    [pass endEncoding];
  }
}

/** A pass without a picture that writes [words] words into [buffer], from [source] if there is one. */
- (void)write:(NSUInteger)words to:(id<MTLBuffer>)buffer at:(NSUInteger)to from:(id<MTLBuffer>)source at:(NSUInteger)from orValue:(uint8_t)value {
  [self endEncoding];
  MTLRenderPassDescriptor *descriptor = [MTLRenderPassDescriptor renderPassDescriptor];
  descriptor.renderTargetWidth = descriptor.renderTargetHeight = descriptor.defaultRasterSampleCount = 1;
  id<MTLRenderCommandEncoder> pass = [_commands renderCommandEncoderWithDescriptor:descriptor];
  [pass setRenderPipelineState:source != nil ? copy_words : fill_words];
  if (source != nil) {
    [pass setVertexBuffer:source offset:from atIndex:0];
  } else {
    const uint32_t word = value * 0x01010101u;
    [pass setVertexBytes:&word length:sizeof word atIndex:0];
  }
  [pass setVertexBuffer:buffer offset:to atIndex:1];
  [pass drawPrimitives:MTLPrimitiveTypePoint vertexStart:0 vertexCount:words];
  [pass endEncoding];
}

- (void)copyFromBuffer:(id<MTLBuffer>)source
          sourceOffset:(NSUInteger)from
              toBuffer:(id<MTLBuffer>)destination
     destinationOffset:(NSUInteger)to
                  size:(NSUInteger)size {
  if (is_whole_words(from, to, size)) {
    [self write:size / 4 to:destination at:to from:source at:from orValue:0];
  } else {
    [self.blit copyFromBuffer:source sourceOffset:from toBuffer:destination destinationOffset:to size:size];
  }
}

- (void)fillBuffer:(id<MTLBuffer>)buffer range:(NSRange)range value:(uint8_t)value {
  if (is_whole_words(0, range.location, range.length)) {
    [self write:range.length / 4 to:buffer at:range.location from:nil at:0 orValue:value];
  } else {
    [self.blit fillBuffer:buffer range:range value:value];
  }
}

@end

/** Watches one layer for the end of its frames. */
@interface PixelPlayerRest : NSObject
@end

@implementation PixelPlayerRest {
  __weak CAMetalLayer *_layer;
  std::atomic<uint64_t> _lastFrame;
  std::atomic<bool> _isWaiting;
  CGSize _size;
}

- (instancetype)initWithLayer:(CAMetalLayer *)layer {
  if ((self = [super init])) _layer = layer;
  return self;
}

- (void)frameBegins:(CAMetalLayer *)layer {
  const CGSize size = layer.drawableSize;
  if (!CGSizeEqualToSize(size, _size)) {
    layer.maximumDrawableCount = CGSizeEqualToSize(_size, CGSizeZero) ? 2 : 3;
    _size = size;
  }
  _lastFrame = clock_gettime_nsec_np(CLOCK_UPTIME_RAW);
  if (!_isWaiting.exchange(true)) [self waitFor:kRestNanos];
}

- (void)waitFor:(int64_t)nanos {
  static dispatch_queue_t queue = dispatch_queue_create("com.pixel.player.rest", DISPATCH_QUEUE_SERIAL_WITH_AUTORELEASE_POOL);
  dispatch_after(dispatch_time(DISPATCH_TIME_NOW, nanos), queue, ^{
    const int64_t left = kRestNanos - static_cast<int64_t>(clock_gettime_nsec_np(CLOCK_UPTIME_RAW) - self->_lastFrame);
    if (left > 0) {
      [self waitFor:left];
      return;
    }
    self->_isWaiting = false;
    CAMetalLayer *layer = self->_layer;
    if (layer == nil) return;
    // The layer hands out what is not on the screen. A frame that begins meanwhile waits for it.
    NSMutableArray<id<CAMetalDrawable>> *spare = [NSMutableArray array];
    for (NSUInteger i = 1; i < layer.maximumDrawableCount; i++) {
      id<CAMetalDrawable> drawable = reinterpret_cast<id (*)(id, SEL)>(next_drawable)(layer, @selector(nextDrawable));
      if (drawable == nil) break;
      [spare addObject:drawable];
    }
    for (id<CAMetalDrawable> drawable in spare) {
      if (IOSurfaceRef surface = drawable.texture.iosurface) IOSurfaceSetPurgeable(surface, kIOSurfacePurgeableEmpty, nullptr);
    }
    if (layer.maximumDrawableCount != 2) layer.maximumDrawableCount = 2;
    if (bytes_in_use() > bytes_without_garbage + kGarbageBytes) dispatch_semaphore_signal(has_garbage);
  });
}

@end

namespace {

char rest_key;

id next_watched_drawable(CAMetalLayer *self, SEL selector) {
  PixelPlayerRest *rest = objc_getAssociatedObject(self, &rest_key);
  if (rest == nil) {
    rest = [[PixelPlayerRest alloc] initWithLayer:self];
    objc_setAssociatedObject(self, &rest_key, rest, OBJC_ASSOCIATION_RETAIN);
  }
  [rest frameBegins:self];
  id<CAMetalDrawable> drawable = reinterpret_cast<id (*)(id, SEL)>(next_drawable)(self, selector);
  if (IOSurfaceRef surface = drawable.texture.iosurface) IOSurfaceSetPurgeable(surface, kIOSurfacePurgeableNonVolatile, nullptr);
  return drawable;
}

id upload_encoder(id self, SEL) { return [[PixelPlayerUploads alloc] initWithCommands:self]; }

typedef id<MTLTexture> (*NewTexture)(id, SEL, MTLTextureDescriptor *) NS_RETURNS_RETAINED;

id<MTLTexture> new_drawable_texture(id self, SEL selector, MTLTextureDescriptor *descriptor) NS_RETURNS_RETAINED;

id<MTLTexture> new_drawable_texture(id self, SEL selector, MTLTextureDescriptor *descriptor) {
  if (descriptor.textureType == MTLTextureType2D && descriptor.usage == MTLTextureUsageShaderRead && copy_pipeline(descriptor.pixelFormat) != nil) {
    descriptor = [descriptor copy];
    descriptor.usage |= MTLTextureUsageRenderTarget;
  }
  return reinterpret_cast<NewTexture>(new_texture)(self, selector, descriptor);
}

IMP replace(Class owner, SEL selector, IMP replacement) { return method_setImplementation(class_getInstanceMethod(owner, selector), replacement); }

}  // namespace

extern "C" {

/** Once, on any thread, and best before there is a window. What is made before is drawn as ever. */
GRAPHICS(void, prepare)(JNIEnv *, jclass) {
  @autoreleasepool {
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    if (device == nil || !device.hasUnifiedMemory) return;
    id<MTLLibrary> library = [device newLibraryWithSource:kShaders options:nil error:nil];
    if (library == nil) return;
    copy_words = buffer_pipeline(library, @"copy_words");
    fill_words = buffer_pipeline(library, @"fill_words");
    copy_bgra = pipeline(library, @"copy4", MTLPixelFormatBGRA8Unorm);
    copy_rgba = pipeline(library, @"copy4", MTLPixelFormatRGBA8Unorm);
    copy_r = pipeline(library, @"copy1", MTLPixelFormatR8Unorm);
    halve_bgra = pipeline(library, @"halve", MTLPixelFormatBGRA8Unorm);
    halve_rgba = pipeline(library, @"halve", MTLPixelFormatRGBA8Unorm);
    halve_r = pipeline(library, @"halve", MTLPixelFormatR8Unorm);
    MTLSamplerDescriptor *sampler = [MTLSamplerDescriptor new];
    sampler.minFilter = sampler.magFilter = MTLSamplerMinMagFilterLinear;
    linear = [device newSamplerStateWithDescriptor:sampler];

    const Class device_class = object_getClass(device), commands_class = object_getClass([[device newCommandQueue] commandBuffer]);
    new_texture = class_getMethodImplementation(device_class, @selector(newTextureWithDescriptor:));
    blit_encoder = class_getMethodImplementation(commands_class, @selector(blitCommandEncoder));
    next_drawable = class_getMethodImplementation(CAMetalLayer.class, @selector(nextDrawable));
    std::atomic_thread_fence(std::memory_order_release);
    replace(device_class, @selector(newTextureWithDescriptor:), reinterpret_cast<IMP>(new_drawable_texture));
    replace(commands_class, @selector(blitCommandEncoder), reinterpret_cast<IMP>(upload_encoder));
    replace(CAMetalLayer.class, @selector(nextDrawable), reinterpret_cast<IMP>(next_watched_drawable));
  }
}

/** Waits until no window draws and a lot of memory was taken since the last call. */
GRAPHICS(void, awaitGarbage)(JNIEnv *, jclass) {
  bytes_without_garbage = bytes_in_use();
  dispatch_semaphore_wait(has_garbage, DISPATCH_TIME_FOREVER);
}

}  // extern "C"
