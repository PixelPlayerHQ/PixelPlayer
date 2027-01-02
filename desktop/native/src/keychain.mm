#import <Foundation/Foundation.h>
#import <Security/Security.h>

#include "jni_util.h"

// Passwords and tokens in the login keychain of the user.

namespace {

using pixelplayer::fromJava;

NSMutableDictionary *query(JNIEnv *env, jbyteArray service, jbyteArray account) {
  return [@{
    (__bridge id)kSecClass : (__bridge id)kSecClassGenericPassword,
    (__bridge id)kSecAttrService : @(fromJava(env, service).c_str()),
    (__bridge id)kSecAttrAccount : @(fromJava(env, account).c_str()),
  } mutableCopy];
}

}  // namespace

#define KEYCHAIN(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_server_KeychainBridge_##name

extern "C" {

/** 0, or the error number of the Security framework. */
KEYCHAIN(jint, store)(JNIEnv *env, jclass, jbyteArray service, jbyteArray account, jbyteArray label, jbyteArray secret) {
  @autoreleasepool {
    NSMutableDictionary *item = query(env, service, account);
    const std::string bytes = fromJava(env, secret);
    NSDictionary *values = @{
      (__bridge id)kSecValueData : [NSData dataWithBytes:bytes.data() length:bytes.size()],
      (__bridge id)kSecAttrLabel : @(fromJava(env, label).c_str()),
    };
    OSStatus status = SecItemUpdate((__bridge CFDictionaryRef)item, (__bridge CFDictionaryRef)values);
    if (status == errSecItemNotFound) {
      [item addEntriesFromDictionary:values];
      status = SecItemAdd((__bridge CFDictionaryRef)item, nullptr);
    }
    return status;
  }
}

/** Null when there is none, or when the user does not allow it. */
KEYCHAIN(jbyteArray, load)(JNIEnv *env, jclass, jbyteArray service, jbyteArray account) {
  @autoreleasepool {
    NSMutableDictionary *item = query(env, service, account);
    item[(__bridge id)kSecReturnData] = @YES;
    CFTypeRef found = nullptr;
    if (SecItemCopyMatching((__bridge CFDictionaryRef)item, &found) != errSecSuccess) return nullptr;
    NSData *data = CFBridgingRelease(found);
    const auto *bytes = static_cast<const uint8_t *>(data.bytes);
    return pixelplayer::toJava(env, {bytes, bytes + data.length});
  }
}

KEYCHAIN(jint, remove)(JNIEnv *env, jclass, jbyteArray service, jbyteArray account) {
  @autoreleasepool {
    const OSStatus status = SecItemDelete((__bridge CFDictionaryRef)query(env, service, account));
    return status == errSecItemNotFound ? errSecSuccess : status;
  }
}

}  // extern "C"
