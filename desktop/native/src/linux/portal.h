#pragma once

#include <optional>
#include <string>
#include <vector>

// What the desktop does for all programs, over D-Bus: org.freedesktop.portal.Desktop. GNOME, KDE and
// the others each have their own behind it. Everything here waits for an answer.

namespace pixelplayer {

/** The proxy for [url] in the settings of the desktop, as scheme://host:port. Empty for none. */
std::string portalProxy(const std::string& url);

/** A setting that is a text, a number or a yes (1) and no (0), as text. */
std::optional<std::string> portalSetting(const char* group, const char* key);

enum class Dialog { kFolder, kOpenPlaylist, kSavePlaylist };

/** The path that was chosen. [name] is the one to save under at first. Null when it was cancelled, or there is no dialog. */
std::optional<std::string> portalDialog(Dialog dialog, const std::string& title, const std::string& name);

}  // namespace pixelplayer
