#include "gio.h"

#include <cstring>
#include <utility>

namespace pixelplayer {

Gio::Gio() : Library({"libgio-2.0.so.0"}) {
#define F(name) find(name, #name);
  GIO_FUNCTIONS(F)
#undef F
}

const Gio& Gio::shared() {
  static const Gio library;
  return library;
}

Value Value::unpacked() const {
  const Gio& gio = Gio::shared();
  Value inner(gio.g_variant_ref_sink(value_));
  while (inner.is("v")) inner = Value(gio.g_variant_get_variant(inner.get()));
  return inner;
}

bool Value::is(const char* type) const { return value_ && strcmp(Gio::shared().g_variant_get_type_string(value_), type) == 0; }

Bus::Bus() {
  const Gio& gio = Gio::shared();
  if (!gio.isComplete()) return;
  GError* problem = nullptr;
  connection_ = gio.g_bus_get_sync(G_BUS_TYPE_SESSION, nullptr, &problem);
  if (problem) gio.g_error_free(problem);
  // The app can do without.
  if (connection_) gio.g_dbus_connection_set_exit_on_close(connection_, FALSE);
}

Bus::~Bus() {
  if (connection_) Gio::shared().g_object_unref(connection_);
}

Value Bus::call(const char* service, const std::string& path, const char* interface, const char* method, GVariant* arguments, int timeoutMs,
                std::string* error) {
  const Gio& gio = Gio::shared();
  GError* problem = nullptr;
  Value answer(gio.g_dbus_connection_call_sync(connection_, service, path.c_str(), interface, method, arguments, nullptr, G_DBUS_CALL_FLAGS_NONE,
                                               timeoutMs, nullptr, &problem));
  if (problem) {
    if (error) {
      char* name = gio.g_dbus_error_get_remote_error(problem);
      *error = name ? name : "";
      gio.g_free(name);
    }
    gio.g_error_free(problem);
  }
  return answer;
}

Value Bus::ask(const char* service, const char* interface, const char* signal, const std::function<std::string(Bus&)>& call) {
  const Gio& gio = Gio::shared();
  struct Answers {
    std::map<std::string, Value> byPath;
    bool isGone = false;
  } answers;
  // Signals come to the loop of the thread that wants them, and only while that runs.
  GMainContext* loop = gio.g_main_context_new();
  gio.g_main_context_push_thread_default(loop);
  const auto onSignal = [](GDBusConnection*, const char*, const char* path, const char*, const char*, GVariant* values, void* to) {
    static_cast<Answers*>(to)->byPath[path] = Value(Gio::shared().g_variant_ref_sink(values));
  };
  const auto onOwner = [](GDBusConnection*, const char*, const char*, const char*, const char*, GVariant* values, void* to) {
    const Value all(Gio::shared().g_variant_ref_sink(values));
    if (all.child(2).text().empty()) static_cast<Answers*>(to)->isGone = true;
  };
  // The path of the object is only known when it may have answered already, so all of them are heard.
  const guint signals[] = {
      gio.g_dbus_connection_signal_subscribe(connection_, service, interface, signal, nullptr, nullptr, G_DBUS_SIGNAL_FLAGS_NONE, onSignal, &answers, nullptr),
      gio.g_dbus_connection_signal_subscribe(connection_, "org.freedesktop.DBus", "org.freedesktop.DBus", "NameOwnerChanged", "/org/freedesktop/DBus",
                                             service, G_DBUS_SIGNAL_FLAGS_NONE, onOwner, &answers, nullptr),
  };
  const std::string path = call(*this);
  Value answer;
  while (!path.empty() && !answers.isGone) {
    const auto found = answers.byPath.find(path);
    if (found != answers.byPath.end()) {
      answer = std::move(found->second);
      break;
    }
    gio.g_main_context_iteration(loop, TRUE);
  }
  for (const guint id : signals) gio.g_dbus_connection_signal_unsubscribe(connection_, id);
  // What is still on its way belongs to this loop.
  while (gio.g_main_context_iteration(loop, FALSE)) {
  }
  gio.g_main_context_pop_thread_default(loop);
  gio.g_main_context_unref(loop);
  return answer;
}

}  // namespace pixelplayer
