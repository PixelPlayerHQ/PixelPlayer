#pragma once

#include <gio/gio.h>

#include <functional>
#include <map>
#include <string>
#include <utility>

#include "library.h"

namespace pixelplayer {

#define GIO_FUNCTIONS(F)                                                                                                        \
  F(g_bus_get_sync) F(g_dbus_connection_set_exit_on_close) F(g_dbus_connection_call_sync) F(g_dbus_connection_signal_subscribe) \
  F(g_dbus_connection_signal_unsubscribe) F(g_dbus_error_get_remote_error) F(g_error_free) F(g_filename_from_uri) F(g_free)     \
  F(g_main_context_iteration) F(g_main_context_new) F(g_main_context_pop_thread_default) F(g_main_context_push_thread_default)  \
  F(g_main_context_unref) F(g_object_unref) F(g_variant_builder_add) F(g_variant_builder_clear) F(g_variant_builder_init)       \
  F(g_variant_get) F(g_variant_get_child_value) F(g_variant_get_data) F(g_variant_get_size) F(g_variant_get_string)             \
  F(g_variant_get_type_string) F(g_variant_get_boolean) F(g_variant_get_int32) F(g_variant_get_uint32) F(g_variant_get_variant) \
  F(g_variant_lookup_value) F(g_variant_n_children) F(g_variant_new) F(g_variant_new_fixed_array) F(g_variant_new_string)       \
  F(g_variant_new_boolean) F(g_variant_new_parsed) F(g_variant_parse) F(g_variant_ref_sink) F(g_variant_unref)

/** GLib, which is in the process anyway for the window. */
struct Gio : Library {
#define F(name) decltype(&::name) name;
  GIO_FUNCTIONS(F)
#undef F

  Gio();
  static const Gio& shared();
};

/** A value of D-Bus that gives itself back. */
class Value {
 public:
  Value() = default;
  /** Takes over [value]. */
  explicit Value(GVariant* value) : value_(value) {}
  Value(Value&& other) noexcept : value_(other.value_) { other.value_ = nullptr; }
  Value& operator=(Value&& other) noexcept {
    std::swap(value_, other.value_);
    return *this;
  }
  ~Value() {
    if (value_) Gio::shared().g_variant_unref(value_);
  }

  explicit operator bool() const { return value_; }
  GVariant* get() const { return value_; }
  Value child(size_t index) const { return Value(Gio::shared().g_variant_get_child_value(value_, index)); }
  /** Without the variants around it. */
  Value unpacked() const;
  bool is(const char* type) const;
  std::string text() const { return Gio::shared().g_variant_get_string(value_, nullptr); }

 private:
  GVariant* value_ = nullptr;
};

/** The bus of the user's session, for one thread. */
class Bus {
 public:
  Bus();
  ~Bus();
  Bus(const Bus&) = delete;
  Bus& operator=(const Bus&) = delete;

  explicit operator bool() const { return connection_; }

  /** What [method] of the [interface] answers. Nothing when it fails, with its name in [error]. */
  Value call(const char* service, const std::string& path, const char* interface, const char* method, GVariant* arguments, int timeoutMs,
             std::string* error = nullptr);

  /**
   * Calls a method that answers with the path of an object, which sends [signal] when the user is
   * done. Nothing when it fails or [service] goes away.
   */
  Value ask(const char* service, const char* interface, const char* signal, const std::function<std::string(Bus&)>& call);

 private:
  GDBusConnection* connection_ = nullptr;
};

}  // namespace pixelplayer
