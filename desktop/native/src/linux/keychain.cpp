#include <optional>
#include <string>
#include <vector>

#include "gio.h"
#include "jni_util.h"

// Passwords and tokens in the Secret Service: GNOME Keyring, KWallet, KeePassXC and others. Where
// there is none, nothing is kept: a login in a file of the app would be there for everybody to read.

namespace {

using namespace pixelplayer;

// The numbers of the Security framework, which Secrets.kt knows from macOS.
constexpr jint kNotAvailable = -25291;  // errSecNotAvailable: there is no keychain
constexpr jint kCancelled = -128;       // errSecUserCanceled
constexpr jint kFailed = -25293;        // errSecAuthFailed

constexpr const char* kService = "org.freedesktop.secrets";
constexpr const char* kPath = "/org/freedesktop/secrets";
constexpr const char* kServiceInterface = "org.freedesktop.Secret.Service";
constexpr const char* kItemInterface = "org.freedesktop.Secret.Item";
constexpr int kPatienceMs = 15'000;

class SecretService {
 public:
  SecretService(JNIEnv* env, jbyteArray service, jbyteArray account) : service_(fromJava(env, service)), account_(fromJava(env, account)) {}

  /** 0 when it is there. */
  jint open() {
    if (!bus_) return kNotAvailable;
    std::string error;
    // The bus is private to this user, and everybody on it may ask for the secret itself.
    const Value answer = call(kPath, kServiceInterface, "OpenSession", gio_.g_variant_new("(sv)", "plain", gio_.g_variant_new_string("")), &error);
    if (!answer) return kNotAvailable;
    session_ = answer.child(1).text();
    return 0;
  }

  jint store(const std::string& label, const std::string& secret) {
    std::string collection;
    if (const jint error = openCollection(collection)) return error;
    GVariantBuilder properties;
    gio_.g_variant_builder_init(&properties, G_VARIANT_TYPE_VARDICT);
    gio_.g_variant_builder_add(&properties, "{sv}", "org.freedesktop.Secret.Item.Label", gio_.g_variant_new_string(label.c_str()));
    gio_.g_variant_builder_add(&properties, "{sv}", "org.freedesktop.Secret.Item.Attributes", attributes());
    GVariant* bytes = gio_.g_variant_new_fixed_array(G_VARIANT_TYPE_BYTE, secret.data(), secret.size(), 1);
    GVariant* value = gio_.g_variant_new("(oay@ays)", session_.c_str(), nullptr, bytes, "text/plain; charset=utf8");
    const Value answer = call(collection, "org.freedesktop.Secret.Collection", "CreateItem", gio_.g_variant_new("(a{sv}@(oayays)b)", &properties, value, TRUE));
    if (!answer) return kFailed;
    return prompt(answer.child(1).text());
  }

  /** Nothing when there is none or the user does not give it out. */
  std::optional<std::vector<uint8_t>> load() {
    for (const std::string& item : items()) {
      if (unlock(item) != 0) return std::nullopt;
      const Value answer = call(item, kItemInterface, "GetSecret", gio_.g_variant_new("(o)", session_.c_str()));
      if (!answer) continue;
      const Value bytes = answer.child(0).child(2);
      const auto* data = static_cast<const uint8_t*>(gio_.g_variant_get_data(bytes.get()));
      return std::vector<uint8_t>(data, data + gio_.g_variant_get_size(bytes.get()));
    }
    return std::nullopt;
  }

  jint remove() {
    for (const std::string& item : items()) {
      if (const jint error = unlock(item)) return error;
      const Value answer = call(item, kItemInterface, "Delete", nullptr);
      if (!answer) return kFailed;
      if (const jint error = prompt(answer.child(0).text())) return error;
    }
    return 0;
  }

 private:
  Value call(const std::string& path, const char* interface, const char* method, GVariant* arguments, std::string* error = nullptr) {
    return bus_.call(kService, path, interface, method, arguments, kPatienceMs, error);
  }

  GVariant* attributes() {
    return gio_.g_variant_new_parsed("{'service': %s, 'account': %s}", service_.c_str(), account_.c_str());
  }

  std::vector<std::string> items() {
    std::vector<std::string> items;
    const Value answer = call(kPath, kServiceInterface, "SearchItems", gio_.g_variant_new("(@a{ss})", attributes()));
    if (!answer) return items;
    // First the ones that are open, then the locked ones.
    for (const size_t list : {0, 1}) {
      const Value paths = answer.child(list);
      for (size_t i = 0; i < gio_.g_variant_n_children(paths.get()); i++) items.push_back(paths.child(i).text());
    }
    return items;
  }

  /** Where new secrets go. A user who never had one is asked to make it. */
  jint openCollection(std::string& path) {
    const Value standard = call(kPath, kServiceInterface, "ReadAlias", gio_.g_variant_new("(s)", "default"));
    if (!standard) return kFailed;
    path = standard.child(0).text();
    if (path != "/") return unlock(path);
    GVariant* arguments = gio_.g_variant_new_parsed("({'org.freedesktop.Secret.Collection.Label': <'Login'>}, 'default')");
    const Value made = call(kPath, kServiceInterface, "CreateCollection", arguments);
    if (!made) return kFailed;
    path = made.child(0).text();
    if (path != "/") return 0;
    Value result;
    if (const jint error = prompt(made.child(1).text(), &result)) return error;
    path = result.text();
    return 0;
  }

  /** Asks the user if it has to. */
  jint unlock(const std::string& object) {
    const Value answer = call(kPath, kServiceInterface, "Unlock", gio_.g_variant_new_parsed("([%o],)", object.c_str()));
    return answer ? prompt(answer.child(1).text()) : kFailed;
  }

  /** What the service wants the user to see. "/" is nothing. */
  jint prompt(const std::string& path, Value* result = nullptr) {
    if (path == "/") return 0;
    const Value answer = bus_.ask(kService, "org.freedesktop.Secret.Prompt", "Completed", [&](Bus&) {
      return call(path, "org.freedesktop.Secret.Prompt", "Prompt", gio_.g_variant_new("(s)", "")) ? path : std::string();
    });
    if (!answer) return kFailed;
    if (gio_.g_variant_get_boolean(answer.child(0).get())) return kCancelled;
    if (result) *result = answer.child(1).unpacked();
    return 0;
  }

  const Gio& gio_ = Gio::shared();
  Bus bus_;
  const std::string service_;
  const std::string account_;
  std::string session_;
};

}  // namespace

#define KEYCHAIN(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_server_KeychainBridge_##name

extern "C" {

/** 0, or an error number of the Security framework of macOS. */
KEYCHAIN(jint, store)(JNIEnv* env, jclass, jbyteArray service, jbyteArray account, jbyteArray label, jbyteArray secret) {
  SecretService secrets(env, service, account);
  const jint error = secrets.open();
  return error ? error : secrets.store(fromJava(env, label), fromJava(env, secret));
}

/** Null when there is none, or when the user does not allow it. */
KEYCHAIN(jbyteArray, load)(JNIEnv* env, jclass, jbyteArray service, jbyteArray account) {
  SecretService secrets(env, service, account);
  if (secrets.open() != 0) return nullptr;
  const auto secret = secrets.load();
  return secret ? toJava(env, *secret) : nullptr;
}

KEYCHAIN(jint, remove)(JNIEnv* env, jclass, jbyteArray service, jbyteArray account) {
  SecretService secrets(env, service, account);
  const jint error = secrets.open();
  return error ? error : secrets.remove();
}

}  // extern "C"
