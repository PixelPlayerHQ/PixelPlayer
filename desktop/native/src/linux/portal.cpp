#include "portal.h"

#include <cstdio>
#include <string>

#include "gio.h"

namespace pixelplayer {

namespace {

constexpr const char* kPortal = "org.freedesktop.portal.Desktop";
constexpr const char* kPath = "/org/freedesktop/portal/desktop";
/** The portal starts with its first question, which takes a moment. */
constexpr int kPatienceMs = 2'000;

void addOption(const Gio& gio, GVariantBuilder& options, const char* name, GVariant* value) {
  gio.g_variant_builder_add(&options, "{sv}", name, value);
}

}  // namespace

std::string portalProxy(const std::string& url) {
  Bus bus;
  if (!bus) return {};
  const Gio& gio = Gio::shared();
  const Value answer = bus.call(kPortal, kPath, "org.freedesktop.portal.ProxyResolver", "Lookup", gio.g_variant_new("(s)", url.c_str()), kPatienceMs);
  if (!answer) return {};
  const Value proxies = answer.child(0);
  if (gio.g_variant_n_children(proxies.get()) == 0) return {};
  const std::string first = proxies.child(0).text();
  return first.compare(0, 9, "direct://") == 0 ? "" : first;
}

std::optional<std::string> portalSetting(const char* group, const char* key) {
  Bus bus;
  if (!bus) return std::nullopt;
  const Gio& gio = Gio::shared();
  // ReadOne is newer, and this one puts a variant into a variant.
  const Value answer = bus.call(kPortal, kPath, "org.freedesktop.portal.Settings", "Read", gio.g_variant_new("(ss)", group, key), kPatienceMs);
  if (!answer) return std::nullopt;
  const Value value = answer.child(0).unpacked();
  if (value.is("s")) return value.text();
  if (value.is("b")) return gio.g_variant_get_boolean(value.get()) ? "1" : "0";
  if (value.is("u")) return std::to_string(gio.g_variant_get_uint32(value.get()));
  if (value.is("i")) return std::to_string(gio.g_variant_get_int32(value.get()));
  return std::nullopt;
}

std::optional<std::string> portalDialog(Dialog dialog, const std::string& title, const std::string& name) {
  Bus bus;
  if (!bus) return std::nullopt;
  const Gio& gio = Gio::shared();
  const Value answer = bus.ask(kPortal, "org.freedesktop.portal.Request", "Response", [&](Bus& bus) -> std::string {
    GVariantBuilder options;
    gio.g_variant_builder_init(&options, G_VARIANT_TYPE_VARDICT);
    if (dialog == Dialog::kFolder) {
      addOption(gio, options, "directory", gio.g_variant_new_boolean(TRUE));
    } else {
      const char* filters = dialog == Dialog::kSavePlaylist ? "[('M3U8', [(0, '*.[mM]3[uU]8')])]" : "[('M3U', [(0, '*.[mM]3[uU]8'), (0, '*.[mM]3[uU]')])]";
      // The macro for a type would link to GLib.
      addOption(gio, options, "filters", gio.g_variant_parse(reinterpret_cast<const GVariantType*>("a(sa(us))"), filters, nullptr, nullptr, nullptr));
    }
    if (!name.empty()) addOption(gio, options, "current_name", gio.g_variant_new_string(name.c_str()));
    std::string error;
    const char* method = dialog == Dialog::kSavePlaylist ? "SaveFile" : "OpenFile";
    const Value request = bus.call(kPortal, kPath, "org.freedesktop.portal.FileChooser", method,
                                   gio.g_variant_new("(ssa{sv})", "", title.c_str(), &options), G_MAXINT, &error);
    if (request) return request.child(0).text();
    fprintf(stderr, "This desktop has no dialog for files (xdg-desktop-portal): %s\n", error.c_str());
    return {};
  });
  // 0 is a choice, 1 none, 2 something else.
  if (!answer || gio.g_variant_get_uint32(answer.child(0).get()) != 0) return std::nullopt;
  const Value uris(gio.g_variant_lookup_value(answer.child(1).get(), "uris", G_VARIANT_TYPE_STRING_ARRAY));
  if (!uris || gio.g_variant_n_children(uris.get()) == 0) return std::nullopt;
  char* path = gio.g_filename_from_uri(uris.child(0).text().c_str(), nullptr, nullptr);
  if (!path) return std::nullopt;
  std::string result = path;
  gio.g_free(path);
  return result;
}

}  // namespace pixelplayer
