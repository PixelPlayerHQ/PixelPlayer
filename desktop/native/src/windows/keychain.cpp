#include "jni_util.h"
#include "text.h"

#include <wincred.h>

// Passwords and tokens in the Credential Manager of the user. Windows keeps them encrypted, for this
// user on this computer.

namespace {

using namespace pixelplayer;

std::wstring targetOf(JNIEnv* env, jbyteArray service, jbyteArray account) { return wide(fromJava(env, service) + "/" + fromJava(env, account)); }

}  // namespace

#define KEYCHAIN(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_server_KeychainBridge_##name

extern "C" {

/** 0, or an error number of Windows. */
KEYCHAIN(jint, store)(JNIEnv* env, jclass, jbyteArray service, jbyteArray account, jbyteArray label, jbyteArray secret) {
  std::string bytes = fromJava(env, secret);
  // 2,560 bytes. A longer one is no password, and no token of the servers we know.
  if (bytes.size() > CRED_MAX_CREDENTIAL_BLOB_SIZE) return ERROR_BUFFER_OVERFLOW;
  std::wstring target = targetOf(env, service, account);
  std::wstring comment = wide(fromJava(env, label)).substr(0, CRED_MAX_STRING_LENGTH - 1);
  std::wstring user = wide(fromJava(env, account)).substr(0, CRED_MAX_USERNAME_LENGTH - 1);
  CREDENTIALW credential = {};
  credential.Type = CRED_TYPE_GENERIC;
  credential.TargetName = target.data();
  credential.Comment = comment.data();
  credential.UserName = user.data();
  credential.CredentialBlobSize = static_cast<DWORD>(bytes.size());
  credential.CredentialBlob = reinterpret_cast<BYTE*>(bytes.data());
  credential.Persist = CRED_PERSIST_LOCAL_MACHINE;
  const jint error = CredWriteW(&credential, 0) ? 0 : static_cast<jint>(GetLastError());
  SecureZeroMemory(bytes.data(), bytes.size());
  return error;
}

/** Null when there is none. */
KEYCHAIN(jbyteArray, load)(JNIEnv* env, jclass, jbyteArray service, jbyteArray account) {
  CREDENTIALW* credential = nullptr;
  if (!CredReadW(targetOf(env, service, account).c_str(), CRED_TYPE_GENERIC, 0, &credential)) return nullptr;
  const auto secret = toJava(env, {credential->CredentialBlob, credential->CredentialBlob + credential->CredentialBlobSize});
  CredFree(credential);
  return secret;
}

KEYCHAIN(jint, remove)(JNIEnv* env, jclass, jbyteArray service, jbyteArray account) {
  if (CredDeleteW(targetOf(env, service, account).c_str(), CRED_TYPE_GENERIC, 0)) return 0;
  const DWORD error = GetLastError();
  return error == ERROR_NOT_FOUND ? 0 : static_cast<jint>(error);
}

}  // extern "C"
