#include "mixer.h"

#include <algorithm>
#include <cmath>
#include <utility>

namespace pixelplayer {

namespace {

constexpr double kFadeSeconds = 0.02;
/** How long the equalizer rings on after the last sample. */
constexpr double kTailSeconds = 0.1;

double shape(double level) { return level * level * (3 - 2 * level); }

}  // namespace

double Mixer::Fade::next() {
  level += step;
  if (level >= 1 || level <= 0) {
    level = level >= 1 ? 1 : 0;
    step = 0;
  }
  return shape(level);
}

void Mixer::configure(int sampleRate) {
  sampleRate_ = sampleRate;
  fadeStep_ = 1 / (kFadeSeconds * sampleRate);
  equalizer_.configure(sampleRate);
}

void Mixer::setRunning(bool isRunning, int latencyFrames) {
  latencyFrames_.store(latencyFrames, std::memory_order_release);
  isRunning_.store(isRunning, std::memory_order_release);
}

void Mixer::applyCommands(bool isIdle) {
  if (const MixerSettings* settings = settings_.take()) {
    equalizer_.setTargets(settings->equalizer);
    outputGainTarget_ = settings->gain;
    crossfadeFrames_ = settings->crossfadeFrames;
    if (isIdle) {
      equalizer_.jumpToTargets();
      outputGain_ = outputGainTarget_;
    }
  }
  while (const auto command = commands_.pop()) {
    hasTakenCommand_ = true;
    switch (command->kind) {
      case MixerCommand::kSwitch:
      case MixerCommand::kStop:
        fadeOut(current_, isIdle);
        fadeOut(outgoing_, isIdle);
        retire(std::exchange(next_, nullptr));
        request_ = command->request;
        master_ = {isPlaying_ ? 1.0 : 0.0, 0};
        if (command->voice) {
          setCurrent(command->voice, command->voice->needsFadeIn);
          startSegment(0, false);
          report(MixerEvent::kStarted, command->voice, 0);
        } else {
          positionThen_ = 0;
          startSegment(0, false);
        }
        break;
      case MixerCommand::kSetNext:
        retire(std::exchange(next_, nullptr));
        if (current_.voice || !command->voice) {
          next_ = command->voice;
        } else {
          // The song before has ended while this one was not ready.
          setCurrent(command->voice, false);
          startSegment(0, false);
          report(MixerEvent::kStarted, command->voice, 0);
        }
        break;
      case MixerCommand::kPlay:
        isPlaying_ = true;
        quietFrames_ = 0;
        isQuiet_.store(false, std::memory_order_release);
        if (!current_.voice || current_.voice->ring.consumed() == 0) {
          master_ = {1, 0};
        } else {
          if (master_.level == 0) startSegment(0, false);
          master_.go(true, fadeStep_);
        }
        break;
      case MixerCommand::kPause:
        isPlaying_ = false;
        if (isIdle) {
          master_ = {0, 0};
        } else {
          master_.go(false, fadeStep_);
        }
        break;
      case MixerCommand::kAcknowledge:
        request_ = command->request;
        break;
    }
  }
  if (isIdle) {
    for (Playing& playing : fading_) retire(playing);
    hasTakenCommand_ = false;
    publish(0);
  }
}

void Mixer::setCurrent(Voice* voice, bool isFadingIn) {
  current_ = {};
  current_.voice = voice;
  current_.gain = voice->gain;
  if (isFadingIn) current_.fade = {0, fadeStep_};
}

void Mixer::startSegment(int offset, bool followsLast) {
  segmentStart_ = clock_ + offset;
  segmentPosition_ = current_.voice ? current_.voice->startFrame + current_.voice->ring.consumed() : positionThen_;
  if (!followsLast) lastPosition_ = -1;
}

/** Lets go of a voice without a click. Its level now, whatever it is made of, is where it fades from. */
void Mixer::fadeOut(Playing& playing, bool isIdle) {
  if (!playing.voice) return;
  double level = shape(master_.level);
  if (outgoing_.voice) level *= &playing == &outgoing_ ? std::cos(crossfade_ * M_PI_2) : std::sin(crossfade_ * M_PI_2);
  playing.gain *= level;
  playing.gainStep = 0;
  playing.fade.go(false, fadeStep_);
  if (isIdle || playing.gain == 0 || !playing.fade.isMoving()) {
    retire(playing);
    return;
  }
  Playing* slot = &fading_[0];
  for (Playing& other : fading_) {
    if (!other.voice) {
      slot = &other;
      break;
    }
    if (other.fade.level < slot->fade.level) slot = &other;
  }
  retire(*slot);
  *slot = std::exchange(playing, {});
}

void Mixer::retire(Playing& playing) { retire(std::exchange(playing, {}).voice); }

void Mixer::retire(Voice* voice) {
  if (voice) events_.push({MixerEvent::kRetired, voice, 0});
}

void Mixer::report(MixerEvent::Kind kind, Voice* voice, int offset) {
  int64_t audibleAt = 0;
  if (isRunning_.load(std::memory_order_relaxed)) {
    const int64_t frames = clock_ + offset - timeline_.blockEnd.load(std::memory_order_relaxed) +
                           latencyFrames_.load(std::memory_order_relaxed);
    audibleAt = nowNs_ + frames * 1'000'000'000 / sampleRate_;
  }
  events_.push({kind, voice, audibleAt});
  wake_.signal();
}

int64_t Mixer::remaining(const Playing& playing) const {
  const Voice& voice = *playing.voice;
  const int64_t end = voice.endFrame.load(std::memory_order_acquire);
  const int64_t consumed = voice.ring.consumed();
  if (end >= 0) return end - consumed;
  // Longer than it said: there is at least what was decoded.
  const int64_t minimum = std::max<int64_t>(static_cast<int64_t>(voice.ring.readable()), static_cast<int64_t>(1 / fadeStep_));
  return std::max(voice.durationFrames - voice.startFrame - consumed, minimum);
}

/** The current song is over: the next one takes its place at this very frame. */
void Mixer::advance(int offset) {
  Voice* ended = current_.voice;
  const double gain = current_.gain;
  lastPosition_ = positionThen_ = ended->startFrame + ended->ring.consumed();
  heardUntil_ = clock_ + offset;
  if (!next_) {
    report(MixerEvent::kEnded, ended, offset);
    retire(current_);
    return;
  }
  setCurrent(std::exchange(next_, nullptr), false);
  if (current_.gain != gain) {
    // Songs that run into each other may have different ReplayGain.
    current_.gainStep = (current_.gain - gain) * fadeStep_;
    current_.gain = gain;
  }
  startSegment(offset, true);
  report(MixerEvent::kStarted, current_.voice, offset);
  // After the report: the worker holds on to the old voice until it knows the new one.
  retire(ended);
}

/** Adds the voice to [output]. Returns how many frames it had; fewer than asked when it ended or ran dry. */
int Mixer::play(Playing& playing, double* output, int frames, const double* levels) {
  Voice& voice = *playing.voice;
  // In this order: when the end is known, everything up to it can be read.
  const bool isComplete = voice.endFrame.load(std::memory_order_acquire) >= 0;
  const auto ready = static_cast<int>(std::min<size_t>(voice.ring.readable(), INT32_MAX));
  if (playing.isStarved) {
    if (!isComplete && ready < sampleRate_ * voice.recoverySeconds) return 0;
    playing.isStarved = false;
    playing.fade = {0, fadeStep_};
  }
  const bool isRunningDry = !isComplete && ready < frames;
  // The fade ends with what was ready. More may have come since, which is for after the gap.
  const int available = std::min(ready, frames);
  int done = 0;
  while (done < available) {
    size_t run = static_cast<size_t>(available - done);
    const float* input = voice.ring.peek(run);
    const int count = static_cast<int>(run);
    double* out = output + done * 2;
    if (!levels && !isRunningDry && playing.gain == 1 && playing.gainStep == 0 && playing.fade.level == 1 && !playing.fade.isMoving()) {
      for (int i = 0; i < count * 2; i++) out[i] += input[i];
    } else {
      for (int i = 0; i < count; i++) {
        if (playing.gainStep != 0) {
          playing.gain += playing.gainStep;
          if ((playing.gain - voice.gain) * playing.gainStep >= 0) {
            playing.gain = voice.gain;
            playing.gainStep = 0;
          }
        }
        double gain = playing.gain * (playing.fade.isMoving() ? playing.fade.next() : shape(playing.fade.level));
        if (levels) gain *= levels[done + i];
        if (isRunningDry) gain *= 1 - static_cast<double>(done + i + 1) / ready;
        out[i * 2] += input[i * 2] * gain;
        out[i * 2 + 1] += input[i * 2 + 1] * gain;
      }
    }
    voice.ring.consume(run);
    done += count;
  }
  playing.isStarved = isRunningDry;
  const auto left = static_cast<int64_t>(voice.ring.readable());
  const int64_t wakeLevel = voice.wakeLevel.load(std::memory_order_acquire);
  if (left < wakeLevel) {
    voice.wakeLevel.store(0, std::memory_order_release);
    wake_.signal();
  }
  return done;
}

void Mixer::startCrossfade() {
  outgoing_ = std::exchange(current_, {});
  lastPosition_ = outgoing_.voice->startFrame + outgoing_.voice->ring.consumed();
  setCurrent(std::exchange(next_, nullptr), false);
  crossfade_ = 0;
}

void Mixer::mix(int frames) {
  std::fill_n(mixed_, frames * 2, 0.0);
  const int shortFade = static_cast<int>(1 / fadeStep_);
  int done = 0;
  while (done < frames) {
    int count = frames - done;
    const bool isRunning = isPlaying_ || master_.isMoving();
    // Nothing of the song is used up after the fade of a pause.
    if (master_.step < 0) count = std::min(count, static_cast<int>(std::ceil(master_.level / fadeStep_)));

    if (isRunning && crossfadeFrames_ > 0 && next_ && current_.voice && !outgoing_.voice) {
      const int64_t length = std::min({crossfadeFrames_, current_.voice->durationFrames / 2, next_->durationFrames / 2});
      const int64_t left = remaining(current_);
      if (left > length) {
        count = static_cast<int>(std::min<int64_t>(count, left - length));
      } else if (left >= shortFade) {
        startCrossfade();
        startSegment(done, true);
        report(MixerEvent::kStarted, current_.voice, done);
      }
    }

    for (Playing& playing : fading_) {
      if (!playing.voice) continue;
      const int played = play(playing, mixed_ + done * 2, count, nullptr);
      if (played < count || playing.fade.level == 0) retire(playing);
    }

    if (isRunning) {
      const bool isCrossing = outgoing_.voice != nullptr;
      const bool hasLevels = isCrossing || master_.level != 1 || master_.isMoving();
      if (hasLevels) {
        const double step = isCrossing ? (1 - crossfade_) / static_cast<double>(std::max<int64_t>(1, remaining(outgoing_))) : 0;
        for (int i = 0; i < count; i++) {
          const double master = master_.isMoving() ? master_.next() : shape(master_.level);
          levels_[0][i] = levels_[1][i] = master;
          if (isCrossing) {
            const double angle = std::min(1.0, crossfade_ + step * (i + 1)) * M_PI_2;
            levels_[0][i] *= std::sin(angle);
            levels_[1][i] *= std::cos(angle);
          }
        }
        if (isCrossing) {
          play(outgoing_, mixed_ + done * 2, count, levels_[1]);
          crossfade_ = std::min(1.0, crossfade_ + step * count);
        }
      }
      int offset = 0;
      while (current_.voice && offset < count) {
        offset += play(current_, mixed_ + (done + offset) * 2, count - offset, hasLevels ? levels_[0] + offset : nullptr);
        const int64_t end = current_.voice->endFrame.load(std::memory_order_acquire);
        if (end >= 0 && current_.voice->ring.consumed() >= end) {
          advance(done + offset);
        } else if (offset < count) {
          break;
        }
      }
      if (isCrossing && (remaining(outgoing_) <= 0 || crossfade_ >= 1)) retire(outgoing_);
    }
    done += count;
  }
}

void Mixer::render(float* output, int frames, int64_t nowNs) {
  nowNs_ = nowNs;
  applyCommands(false);
  for (int done = 0; done < frames;) {
    const int count = std::min(frames - done, kBlock);
    float* out = output + done * 2;

    const bool wasFading = std::any_of(fading_.begin(), fading_.end(), [](const Playing& p) { return p.voice != nullptr; });
    const bool isHeard = wasFading || (current_.voice && (isPlaying_ || master_.isMoving()));
    if (isHeard) quietFrames_ = 0;
    if (isQuiet_.load(std::memory_order_relaxed) && !isHeard) {
      std::fill_n(out, count * 2, 0.0f);
    } else {
      if (isHeard) isQuiet_.store(false, std::memory_order_release);
      // One song at its own level cannot get louder than its file.
      const bool isLimiting = wasFading || outgoing_.voice || current_.gain > 1 || (next_ && (crossfadeFrames_ > 0 || next_->gain > 1));
      mix(count);
      equalizer_.process(mixed_, count, isLimiting);
      for (int i = 0; i < count; i++) {
        if (outputGain_ != outputGainTarget_) {
          outputGain_ += (outputGainTarget_ - outputGain_) * fadeStep_ * 4;
          if (std::abs(outputGain_ - outputGainTarget_) < 1e-6) outputGain_ = outputGainTarget_;
        }
        out[i * 2] = static_cast<float>(mixed_[i * 2] * outputGain_);
        out[i * 2 + 1] = static_cast<float>(mixed_[i * 2 + 1] * outputGain_);
      }
      if (!isHeard) {
        quietFrames_ += count;
        if (quietFrames_ > latencyFrames_.load(std::memory_order_relaxed) + sampleRate_ * kTailSeconds) {
          isQuiet_.store(true, std::memory_order_release);
          wake_.signal();
        }
      }
    }
    clock_ += count;
    done += count;
  }
  publish(frames);
  if (std::exchange(hasTakenCommand_, false)) wake_.signal();
}

void Mixer::publish(int frames) {
  if (current_.voice) {
    positionThen_ = current_.voice->startFrame + current_.voice->ring.consumed();
    // While paused, the time goes on without the song.
    if (isPlaying_ || master_.isMoving()) heardUntil_ = clock_;
  }
  const auto relaxed = std::memory_order_relaxed;
  const uint32_t version = timeline_.version.load(relaxed);
  timeline_.version.store(version + 1, relaxed);
  std::atomic_thread_fence(std::memory_order_release);
  timeline_.blockStartNs.store(nowNs_, relaxed);
  timeline_.blockEnd.store(clock_, relaxed);
  timeline_.blockFrames.store(frames, relaxed);
  timeline_.heardUntil.store(heardUntil_, relaxed);
  timeline_.positionThen.store(positionThen_, relaxed);
  timeline_.segmentStart.store(segmentStart_, relaxed);
  timeline_.segmentPosition.store(segmentPosition_, relaxed);
  timeline_.lastPosition.store(lastPosition_, relaxed);
  timeline_.rate.store(sampleRate_, relaxed);
  timeline_.request.store(request_, relaxed);
  timeline_.version.store(version + 2, std::memory_order_release);
}

Mixer::Position Mixer::position(int64_t nowNs) const {
  const auto relaxed = std::memory_order_relaxed;
  int64_t blockStartNs, blockEnd, blockFrames, heardUntil, positionThen, segmentStart, segmentPosition, lastPosition, rate;
  uint32_t request, version;
  do {
    version = timeline_.version.load(std::memory_order_acquire);
    blockStartNs = timeline_.blockStartNs.load(relaxed);
    blockEnd = timeline_.blockEnd.load(relaxed);
    blockFrames = timeline_.blockFrames.load(relaxed);
    heardUntil = timeline_.heardUntil.load(relaxed);
    positionThen = timeline_.positionThen.load(relaxed);
    segmentStart = timeline_.segmentStart.load(relaxed);
    segmentPosition = timeline_.segmentPosition.load(relaxed);
    lastPosition = timeline_.lastPosition.load(relaxed);
    rate = timeline_.rate.load(relaxed);
    request = timeline_.request.load(relaxed);
    std::atomic_thread_fence(std::memory_order_acquire);
  } while ((version & 1) || timeline_.version.load(relaxed) != version);

  int64_t position = positionThen;
  if (isRunning_.load(std::memory_order_acquire)) {
    // The first frame of the last block is heard one latency after the callback for it.
    const int64_t elapsed = std::clamp<int64_t>((nowNs - blockStartNs) * rate / 1'000'000'000, 0, blockFrames);
    const int64_t audible = blockEnd - blockFrames + elapsed - latencyFrames_.load(std::memory_order_acquire);
    if (audible < segmentStart) {
      position = lastPosition < 0 ? segmentPosition : std::max<int64_t>(0, lastPosition - (segmentStart - audible));
    } else {
      position = std::max(segmentPosition, positionThen - std::max<int64_t>(0, heardUntil - audible));
    }
  }
  return {position * 1000 / rate, request};
}

}  // namespace pixelplayer
