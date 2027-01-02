// Checks on this Mac that the uploads of src/graphics.mm end up in a texture bit for bit as those of a
// blit encoder do. native/build.sh uploads
#include "graphics.mm"

#include <mach/mach.h>

#include <cstdio>
#include <initializer_list>

namespace {

constexpr int kWidth = 513, kHeight = 300;

double graphics_mb() {
  task_vm_info_data_t info;
  mach_msg_type_number_t count = TASK_VM_INFO_COUNT;
  task_info(mach_task_self(), TASK_VM_INFO, reinterpret_cast<task_info_t>(&info), &count);
  return info.ledger_tag_graphics_footprint / 1048576.0;
}

/** What one level of a texture holds after a whole upload, one of a part, and mipmaps if it is not the first. */
NSData *uploaded(MTLPixelFormat format, int bytes, int level) {
  id<MTLDevice> device = MTLCreateSystemDefaultDevice();
  id<MTLCommandQueue> queue = [device newCommandQueue];
  MTLTextureDescriptor *descriptor = [MTLTextureDescriptor texture2DDescriptorWithPixelFormat:format width:kWidth height:kHeight mipmapped:level > 0];
  descriptor.storageMode = MTLStorageModePrivate;
  descriptor.usage = MTLTextureUsageShaderRead;
  id<MTLTexture> texture = [device newTextureWithDescriptor:descriptor];
  id<MTLBuffer> source = [device newBufferWithLength:kWidth * kHeight * bytes * 2 options:MTLResourceStorageModeShared];
  auto pixels = static_cast<uint8_t *>(source.contents);
  for (NSUInteger i = 0; i < source.length; i++) pixels[i] = static_cast<uint8_t>(i * 2654435761u >> 24);

  id<MTLCommandBuffer> commands = [queue commandBuffer];
  id<MTLBlitCommandEncoder> encoder = [commands blitCommandEncoder];
  [encoder copyFromBuffer:source sourceOffset:16 sourceBytesPerRow:kWidth * bytes sourceBytesPerImage:kWidth * kHeight * bytes
               sourceSize:MTLSizeMake(kWidth, kHeight, 1) toTexture:texture destinationSlice:0 destinationLevel:0 destinationOrigin:MTLOriginMake(0, 0, 0)];
  [encoder copyFromBuffer:source sourceOffset:kWidth * kHeight * bytes sourceBytesPerRow:200 * bytes sourceBytesPerImage:200 * 55 * bytes
               sourceSize:MTLSizeMake(77, 55, 1) toTexture:texture destinationSlice:0 destinationLevel:0 destinationOrigin:MTLOriginMake(33, 101, 0)];
  if (level > 0) [encoder generateMipmapsForTexture:texture];
  [encoder endEncoding];
  [commands commit];
  [commands waitUntilCompleted];
  static bool is_first = true;
  if (is_first) printf("%.0f MB of graphics memory after an upload\n", graphics_mb());
  is_first = false;

  const int width = kWidth >> level, height = kHeight >> level;
  id<MTLBuffer> result = [device newBufferWithLength:width * height * bytes options:MTLResourceStorageModeShared];
  commands = [queue commandBuffer];
  encoder = [commands blitCommandEncoder];
  [encoder copyFromTexture:texture sourceSlice:0 sourceLevel:level sourceOrigin:MTLOriginMake(0, 0, 0) sourceSize:MTLSizeMake(width, height, 1)
                  toBuffer:result destinationOffset:0 destinationBytesPerRow:width * bytes destinationBytesPerImage:width * height * bytes];
  [encoder endEncoding];
  [commands commit];
  [commands waitUntilCompleted];
  return [NSData dataWithBytes:result.contents length:result.length];
}

}  // namespace

int main() {
  @autoreleasepool {
    const struct { MTLPixelFormat format; int bytes; } formats[] = {{MTLPixelFormatBGRA8Unorm, 4}, {MTLPixelFormatRGBA8Unorm, 4}, {MTLPixelFormatR8Unorm, 1}};
    Java_com_pixel_player_desktop_Graphics_prepare(nullptr, nullptr);
    NSMutableArray<NSData *> *ours = [NSMutableArray array];
    for (auto [format, bytes] : formats) for (int level : {0, 1}) [ours addObject:uploaded(format, bytes, level)];
    // From here on the encoder of Metal.
    const Class commands = object_getClass([[MTLCreateSystemDefaultDevice() newCommandQueue] commandBuffer]);
    replace(commands, @selector(blitCommandEncoder), blit_encoder);
    int failures = 0, i = 0;
    for (auto [format, bytes] : formats) {
      for (int level : {0, 1}) {
        if ([ours[i++] isEqualToData:uploaded(format, bytes, level)]) continue;
        printf("format %lu, level %d: other pixels than a blit\n", static_cast<unsigned long>(format), level);
        failures++;
      }
    }
    puts(failures ? "FAILED" : "The uploads are the same");
    return failures ? 1 : 0;
  }
}
