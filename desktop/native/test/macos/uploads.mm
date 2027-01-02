// Checks on this Mac that what src/graphics.mm makes of a blit encoder leaves the same bytes behind as
// the one of Metal, and in the same order. native/build.sh uploads
#include "graphics.mm"

#include <mach/mach.h>

#include <cstdio>

namespace {

constexpr int kWidth = 513, kHeight = 300;

id<MTLDevice> device = MTLCreateSystemDefaultDevice();
id<MTLCommandQueue> queue = [device newCommandQueue];

double graphics_mb() {
  task_vm_info_data_t info;
  mach_msg_type_number_t count = TASK_VM_INFO_COUNT;
  task_info(mach_task_self(), TASK_VM_INFO, reinterpret_cast<task_info_t>(&info), &count);
  return info.ledger_tag_graphics_footprint / 1048576.0;
}

/** Records with one encoder and waits until the GPU is through. */
void run(void (^record)(id<MTLBlitCommandEncoder>)) {
  id<MTLCommandBuffer> commands = [queue commandBuffer];
  id<MTLBlitCommandEncoder> encoder = [commands blitCommandEncoder];
  record(encoder);
  [encoder endEncoding];
  [commands commit];
  [commands waitUntilCompleted];
}

/** A buffer of bytes that differ with [seed]. */
id<MTLBuffer> noise(NSUInteger length, uint32_t seed) {
  id<MTLBuffer> buffer = [device newBufferWithLength:length options:MTLResourceStorageModeShared];
  auto bytes = static_cast<uint8_t *>(buffer.contents);
  for (NSUInteger i = 0; i < length; i++) bytes[i] = static_cast<uint8_t>((i + seed) * 2654435761u >> 24);
  return buffer;
}

id<MTLTexture> texture(MTLTextureType type, MTLPixelFormat format, int width, int height, int levels) {
  MTLTextureDescriptor *descriptor = [MTLTextureDescriptor new];
  descriptor.textureType = type;
  descriptor.pixelFormat = format;
  descriptor.width = width;
  descriptor.height = height;
  descriptor.depth = type == MTLTextureType3D ? 3 : 1;
  descriptor.arrayLength = type == MTLTextureType2DArray ? 2 : 1;
  descriptor.mipmapLevelCount = levels;
  descriptor.storageMode = MTLStorageModePrivate;
  descriptor.usage = MTLTextureUsageShaderRead;
  return [device newTextureWithDescriptor:descriptor];
}

NSData *bytes_of(id<MTLTexture> texture, int bytes, int slice, int level) {
  const int width = MAX(static_cast<int>(texture.width) >> level, 1), height = MAX(static_cast<int>(texture.height) >> level, 1);
  const int depth = static_cast<int>(texture.depth);
  id<MTLBuffer> result = [device newBufferWithLength:width * height * depth * bytes options:MTLResourceStorageModeShared];
  run(^(id<MTLBlitCommandEncoder> encoder) {
    [encoder copyFromTexture:texture sourceSlice:slice sourceLevel:level sourceOrigin:MTLOriginMake(0, 0, 0) sourceSize:MTLSizeMake(width, height, depth)
                    toBuffer:result destinationOffset:0 destinationBytesPerRow:width * bytes destinationBytesPerImage:width * height * bytes];
  });
  return [NSData dataWithBytes:result.contents length:result.length];
}

NSData *bytes_of(id<MTLBuffer> buffer) { return [NSData dataWithBytes:buffer.contents length:buffer.length]; }

/** All of a square texture with 4 bytes per pixel. */
void upload(id<MTLBlitCommandEncoder> encoder, id<MTLBuffer> source, id<MTLTexture> texture, int slice) {
  const NSUInteger size = texture.width;
  [encoder copyFromBuffer:source sourceOffset:0 sourceBytesPerRow:size * 4 sourceBytesPerImage:size * size * 4
               sourceSize:MTLSizeMake(size, size, 1) toTexture:texture destinationSlice:slice destinationLevel:0 destinationOrigin:MTLOriginMake(0, 0, 0)];
}

/** A whole upload and one of a part, and mipmaps if [level] is not the first. */
NSData *picture(MTLPixelFormat format, int bytes, int level) {
  id<MTLTexture> target = texture(MTLTextureType2D, format, kWidth, kHeight, level + 1);
  id<MTLBuffer> source = noise(kWidth * kHeight * bytes * 2, 0);
  run(^(id<MTLBlitCommandEncoder> encoder) {
    [encoder copyFromBuffer:source sourceOffset:16 sourceBytesPerRow:kWidth * bytes sourceBytesPerImage:kWidth * kHeight * bytes
                 sourceSize:MTLSizeMake(kWidth, kHeight, 1) toTexture:target destinationSlice:0 destinationLevel:0 destinationOrigin:MTLOriginMake(0, 0, 0)];
    [encoder copyFromBuffer:source sourceOffset:kWidth * kHeight * bytes sourceBytesPerRow:200 * bytes sourceBytesPerImage:200 * 55 * bytes
                 sourceSize:MTLSizeMake(77, 55, 1) toTexture:target destinationSlice:0 destinationLevel:0 destinationOrigin:MTLOriginMake(33, 101, 0)];
    if (level > 0) [encoder generateMipmapsForTexture:target];
  });
  return bytes_of(target, bytes, 0, level);
}

/** The last slice of a texture with several. */
NSData *slices(MTLTextureType type, int count) {
  id<MTLTexture> target = texture(type, MTLPixelFormatBGRA8Unorm, 64, 64, 2);
  run(^(id<MTLBlitCommandEncoder> encoder) {
    for (int slice = 0; slice < count; slice++) upload(encoder, noise(64 * 64 * 4, slice), target, slice);
    [encoder generateMipmapsForTexture:target];
  });
  return bytes_of(target, 4, count - 1, 1);
}

NSData *volume() {
  id<MTLTexture> target = texture(MTLTextureType3D, MTLPixelFormatRGBA8Unorm, 64, 64, 1);
  run(^(id<MTLBlitCommandEncoder> encoder) {
    [encoder copyFromBuffer:noise(64 * 64 * 4 * 3, 0) sourceOffset:0 sourceBytesPerRow:64 * 4 sourceBytesPerImage:64 * 64 * 4
                 sourceSize:MTLSizeMake(64, 64, 3) toTexture:target destinationSlice:0 destinationLevel:0 destinationOrigin:MTLOriginMake(0, 0, 0)];
    [encoder copyFromBuffer:noise(64 * 64 * 4 * 2, 5) sourceOffset:0 sourceBytesPerRow:64 * 4 sourceBytesPerImage:64 * 64 * 4
                 sourceSize:MTLSizeMake(64, 64, 2) toTexture:target destinationSlice:0 destinationLevel:0 destinationOrigin:MTLOriginMake(0, 0, 1)];
  });
  return bytes_of(target, 4, 0, 0);
}

/** Between buffers, and into a buffer that the CPU can't read, without a texture that needs a render target. */
NSData *buffers() {
  id<MTLBuffer> hidden = [device newBufferWithLength:4096 options:MTLResourceStorageModePrivate], result = noise(4096, 1);
  run(^(id<MTLBlitCommandEncoder> encoder) {
    [encoder copyFromBuffer:noise(4096, 2) sourceOffset:256 toBuffer:hidden destinationOffset:4 size:2052];
    [encoder fillBuffer:hidden range:NSMakeRange(128, 260) value:0xa5];
    [encoder copyFromBuffer:hidden sourceOffset:4 toBuffer:result destinationOffset:12 size:2052];
  });
  return bytes_of(result);
}

/** The GPU writes the source before it is copied. */
NSData *copy_after_write() {
  id<MTLTexture> picture = texture(MTLTextureType2D, MTLPixelFormatBGRA8Unorm, 64, 64, 1);
  run(^(id<MTLBlitCommandEncoder> encoder) { upload(encoder, noise(64 * 64 * 4, 3), picture, 0); });
  id<MTLBuffer> between = noise(64 * 64 * 4, 4), result = noise(64 * 64 * 4, 5);
  run(^(id<MTLBlitCommandEncoder> encoder) {
    [encoder copyFromTexture:picture sourceSlice:0 sourceLevel:0 sourceOrigin:MTLOriginMake(0, 0, 0) sourceSize:MTLSizeMake(64, 64, 1)
                    toBuffer:between destinationOffset:0 destinationBytesPerRow:64 * 4 destinationBytesPerImage:64 * 64 * 4];
    [encoder copyFromBuffer:between sourceOffset:0 toBuffer:result destinationOffset:0 size:64 * 64 * 4];
  });
  return bytes_of(result);
}

/** The GPU reads the buffer before it gets other bytes, from a copy or a fill. */
NSData *write_after_read(bool is_fill) {
  id<MTLTexture> picture = texture(MTLTextureType2D, MTLPixelFormatBGRA8Unorm, 64, 64, 1);
  id<MTLBuffer> buffer = noise(64 * 64 * 4, 6);
  run(^(id<MTLBlitCommandEncoder> encoder) {
    upload(encoder, buffer, picture, 0);
    if (is_fill) {
      [encoder fillBuffer:buffer range:NSMakeRange(0, buffer.length) value:7];
    } else {
      [encoder copyFromBuffer:noise(64 * 64 * 4, 8) sourceOffset:0 toBuffer:buffer destinationOffset:0 size:64 * 64 * 4];
    }
  });
  return bytes_of(picture, 4, 0, 0);
}

const struct {
  const char *name;
  NSData *(^bytes)();
} kChecks[] = {
    {"buffers", ^{ return buffers(); }},
    {"BGRA", ^{ return picture(MTLPixelFormatBGRA8Unorm, 4, 0); }},
    {"BGRA, half the size", ^{ return picture(MTLPixelFormatBGRA8Unorm, 4, 1); }},
    {"RGBA", ^{ return picture(MTLPixelFormatRGBA8Unorm, 4, 0); }},
    {"RGBA, half the size", ^{ return picture(MTLPixelFormatRGBA8Unorm, 4, 1); }},
    {"R", ^{ return picture(MTLPixelFormatR8Unorm, 1, 0); }},
    {"R, half the size", ^{ return picture(MTLPixelFormatR8Unorm, 1, 1); }},
    {"array", ^{ return slices(MTLTextureType2DArray, 2); }},
    {"cube", ^{ return slices(MTLTextureTypeCube, 6); }},
    {"volume", ^{ return volume(); }},
    {"copy after a write", ^{ return copy_after_write(); }},
    {"copy after a read", ^{ return write_after_read(false); }},
    {"fill after a read", ^{ return write_after_read(true); }},
};

}  // namespace

int main() {
  @autoreleasepool {
    Java_com_pixel_player_desktop_Graphics_prepare(nullptr, nullptr);
    NSMutableArray<NSData *> *ours = [NSMutableArray array];
    buffers();
    printf("%.0f MB of graphics memory after copies between buffers, ", graphics_mb());
    id<MTLTexture> first = texture(MTLTextureType2D, MTLPixelFormatBGRA8Unorm, 64, 64, 1);
    run(^(id<MTLBlitCommandEncoder> encoder) { upload(encoder, noise(64 * 64 * 4, 0), first, 0); });
    printf("%.0f MB after an upload, ", graphics_mb());
    for (const auto &check : kChecks) [ours addObject:check.bytes()];
    printf("%.0f MB with a blit encoder\n", graphics_mb());
    // From here on the encoder of Metal.
    replace(object_getClass([queue commandBuffer]), @selector(blitCommandEncoder), blit_encoder);
    int failures = 0, i = 0;
    for (const auto &check : kChecks) {
      if ([ours[i++] isEqualToData:check.bytes()]) continue;
      printf("%s: other bytes than a blit\n", check.name);
      failures++;
    }
    puts(failures ? "FAILED" : "The uploads are the same");
    return failures ? 1 : 0;
  }
}
