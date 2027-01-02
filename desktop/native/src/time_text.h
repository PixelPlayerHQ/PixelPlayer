#pragma once

#include <string>

namespace pixelplayer {

/**
 * A time of day the way macOS writes it, for systems that only know it in their own language.
 * [language] is a tag of Language.kt.
 */
std::string timeText(int hour, int minute, bool has24Hours, const std::string& language);

}  // namespace pixelplayer
