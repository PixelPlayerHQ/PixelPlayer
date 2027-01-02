#pragma once

#include <dlfcn.h>

#include <initializer_list>

namespace pixelplayer {

/** A library of the system that may be missing. It is loaded when it is needed and stays. */
class Library {
 public:
  /** The first of [names] that there is. */
  Library(std::initializer_list<const char*> names) {
    for (const char* name : names) {
      if (!handle_) handle_ = dlopen(name, RTLD_NOW | RTLD_LOCAL);
    }
  }

  /** False, for ever, once a function was missing. */
  bool isComplete() const { return handle_; }

  template <typename Function>
  void find(Function& function, const char* name) {
    function = handle_ ? reinterpret_cast<Function>(dlsym(handle_, name)) : nullptr;
    if (!function) handle_ = nullptr;
  }

 private:
  void* handle_ = nullptr;
};

}  // namespace pixelplayer
