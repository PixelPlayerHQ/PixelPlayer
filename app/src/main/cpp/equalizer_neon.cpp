#include <jni.h>
#include <cmath>
#include <cstdint>
#include <algorithm>

#if defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace {

constexpr double kInvPcm16 = 1.0 / 32768.0;
constexpr double kPcm16Scale = 32768.0;
constexpr double kLimiterCeiling = 1.0;
constexpr double kLimiterSnap = 0.9999;
constexpr int kTileFrames = 64;

inline void runFiltersStereoCore(
    double* __restrict smp,
    int frames,
    const int32_t* __restrict slots,
    int activeSlotCount,
    const double* __restrict coeffs,
    double* __restrict st
) noexcept {
    if (activeSlotCount <= 0 || frames <= 0) return;

#if defined(__aarch64__)
    for (int idx = 0; idx < activeSlotCount; ++idx) {
        const int s = slots[idx];
        const int o = s * 5;
        const float64x2_t vb0 = vdupq_n_f64(coeffs[o]);
        const float64x2_t vb1 = vdupq_n_f64(coeffs[o + 1]);
        const float64x2_t vb2 = vdupq_n_f64(coeffs[o + 2]);
        const float64x2_t va1 = vdupq_n_f64(coeffs[o + 3]);
        const float64x2_t va2 = vdupq_n_f64(coeffs[o + 4]);

        const int si = s << 2; // [s1L, s2L, s1R, s2R]
        alignas(16) double s1Init[2] = { st[si], st[si + 2] };
        alignas(16) double s2Init[2] = { st[si + 1], st[si + 3] };
        float64x2_t s1 = vld1q_f64(s1Init);
        float64x2_t s2 = vld1q_f64(s2Init);

        double* ptr = smp;
        double* const stop = smp + (frames << 1);
        while (ptr < stop) {
            const float64x2_t x = vld1q_f64(ptr);
            const float64x2_t y = vfmaq_f64(s1, vb0, x);
            s1 = vfmaq_f64(vfmsq_f64(s2, va1, y), vb1, x);
            s2 = vfmsq_f64(vmulq_f64(vb2, x), va2, y);
            vst1q_f64(ptr, y);
            ptr += 2;
        }

        st[si]     = vgetq_lane_f64(s1, 0);
        st[si + 1] = vgetq_lane_f64(s2, 0);
        st[si + 2] = vgetq_lane_f64(s1, 1);
        st[si + 3] = vgetq_lane_f64(s2, 1);
    }
#else
    for (int idx = 0; idx < activeSlotCount; ++idx) {
        const int s = slots[idx];
        const int o = s * 5;
        const double b0 = coeffs[o];
        const double b1 = coeffs[o + 1];
        const double b2 = coeffs[o + 2];
        const double a1 = coeffs[o + 3];
        const double a2 = coeffs[o + 4];

        const int si = s << 2;
        double s1L = st[si];
        double s2L = st[si + 1];
        double s1R = st[si + 2];
        double s2R = st[si + 3];

        const int end = frames << 1;
        for (int i = 0; i < end; i += 2) {
            const double xL = smp[i];
            const double yL = b0 * xL + s1L;
            s1L = b1 * xL - a1 * yL + s2L;
            s2L = b2 * xL - a2 * yL;
            smp[i] = yL;

            const double xR = smp[i + 1];
            const double yR = b0 * xR + s1R;
            s1R = b1 * xR - a1 * yR + s2R;
            s2R = b2 * xR - a2 * yR;
            smp[i + 1] = yR;
        }

        st[si]     = s1L;
        st[si + 1] = s2L;
        st[si + 2] = s1R;
        st[si + 3] = s2R;
    }
#endif
}

inline int16_t doubleToPcm16(double sample) noexcept {
    // Match Kotlin Double.roundToInt().coerceIn(-32768, 32767) using IEEE half-up rounding.
    const double scaled = sample * kPcm16Scale;
    if (scaled >= 32767.0) return 32767;
    if (scaled <= -32768.0) return -32768;
    const int32_t rounded = static_cast<int32_t>(std::floor(scaled + 0.5));
    return static_cast<int16_t>(std::clamp(rounded, -32768, 32767));
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_lostf1sh_pixelplayeross_data_equalizer_EqualizerNativeDsp_nativeRunFiltersStereo(
    JNIEnv* env,
    jobject /* thiz */,
    jdoubleArray samplesArr,
    jint startFrame,
    jint frames,
    jintArray activeSlotsArr,
    jint activeSlotCount,
    jdoubleArray coeffsArr,
    jdoubleArray stateArr
) {
    if (frames <= 0 || activeSlotCount <= 0) return;

    auto* samples = static_cast<double*>(env->GetPrimitiveArrayCritical(samplesArr, nullptr));
    auto* slots = static_cast<int32_t*>(env->GetPrimitiveArrayCritical(activeSlotsArr, nullptr));
    auto* coeffs = static_cast<double*>(env->GetPrimitiveArrayCritical(coeffsArr, nullptr));
    auto* state = static_cast<double*>(env->GetPrimitiveArrayCritical(stateArr, nullptr));

    if (samples != nullptr && slots != nullptr && coeffs != nullptr && state != nullptr) {
        runFiltersStereoCore(
            samples + (static_cast<size_t>(startFrame) << 1),
            frames,
            slots,
            activeSlotCount,
            coeffs,
            state
        );
    }

    if (state != nullptr) env->ReleasePrimitiveArrayCritical(stateArr, state, 0);
    if (coeffs != nullptr) env->ReleasePrimitiveArrayCritical(coeffsArr, coeffs, JNI_ABORT);
    if (slots != nullptr) env->ReleasePrimitiveArrayCritical(activeSlotsArr, slots, JNI_ABORT);
    if (samples != nullptr) env->ReleasePrimitiveArrayCritical(samplesArr, samples, 0);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_lostf1sh_pixelplayeross_data_equalizer_EqualizerNativeDsp_nativeProcessPcm16StereoSteady(
    JNIEnv* env,
    jobject /* thiz */,
    jobject inputBuffer,
    jint inputByteOffset,
    jobject outputBuffer,
    jint frames,
    jintArray activeSlotsArr,
    jint activeSlotCount,
    jdoubleArray coeffsArr,
    jdoubleArray stateArr,
    jdouble linearGain,
    jdouble sideGain,
    jdouble releaseAlpha,
    jdoubleArray limiterStateArr
) {
    if (frames <= 0) return JNI_TRUE;

    auto* rawIn = static_cast<const uint8_t*>(env->GetDirectBufferAddress(inputBuffer));
    auto* rawOut = static_cast<uint8_t*>(env->GetDirectBufferAddress(outputBuffer));
    if (rawIn == nullptr || rawOut == nullptr) {
        return JNI_FALSE;
    }

    auto* slots = static_cast<int32_t*>(env->GetPrimitiveArrayCritical(activeSlotsArr, nullptr));
    auto* coeffs = static_cast<double*>(env->GetPrimitiveArrayCritical(coeffsArr, nullptr));
    auto* state = static_cast<double*>(env->GetPrimitiveArrayCritical(stateArr, nullptr));
    auto* limArr = static_cast<double*>(env->GetPrimitiveArrayCritical(limiterStateArr, nullptr));

    jboolean ok = JNI_FALSE;
    if (slots != nullptr && coeffs != nullptr && state != nullptr && limArr != nullptr) {
        const auto* inPtr = reinterpret_cast<const int16_t*>(rawIn + inputByteOffset);
        auto* outPtr = reinterpret_cast<int16_t*>(rawOut);
        const bool widen = (sideGain != 1.0);
        double limGain = limArr[0];

        // Process in L1-cache-resident 64-frame tiles (1 KB) so all active biquad filters
        // stream through L1 without bouncing through a heap DoubleArray.
        alignas(16) double tile[kTileFrames * 2];
        int remaining = frames;
        while (remaining > 0) {
            const int chunk = std::min(kTileFrames, remaining);
            const int sampleCount = chunk << 1;

            for (int i = 0; i < sampleCount; ++i) {
                tile[i] = static_cast<double>(inPtr[i]) * kInvPcm16;
            }

            if (activeSlotCount > 0) {
                runFiltersStereoCore(tile, chunk, slots, activeSlotCount, coeffs, state);
            }

            for (int i = 0; i < sampleCount; i += 2) {
                double vL = tile[i];
                double vR = tile[i + 1];
                if (widen) {
                    const double mid = (vL + vR) * 0.5;
                    const double side = (vL - vR) * 0.5 * sideGain;
                    vL = mid + side;
                    vR = mid - side;
                }
                vL *= linearGain;
                vR *= linearGain;
                const double peak = std::max(std::abs(vL), std::abs(vR));
                if (peak > kLimiterCeiling || limGain != 1.0) {
                    const double required = (peak > kLimiterCeiling) ? (kLimiterCeiling / peak) : 1.0;
                    if (required < limGain) {
                        limGain = required;
                    } else {
                        const double released = limGain + (required - limGain) * releaseAlpha;
                        limGain = (released > kLimiterSnap) ? 1.0 : released;
                    }
                    if (limGain != 1.0) {
                        vL *= limGain;
                        vR *= limGain;
                    }
                }
                outPtr[i] = doubleToPcm16(vL);
                outPtr[i + 1] = doubleToPcm16(vR);
            }

            inPtr += sampleCount;
            outPtr += sampleCount;
            remaining -= chunk;
        }

        limArr[0] = limGain;
        ok = JNI_TRUE;
    }

    if (limArr != nullptr) env->ReleasePrimitiveArrayCritical(limiterStateArr, limArr, 0);
    if (state != nullptr) env->ReleasePrimitiveArrayCritical(stateArr, state, 0);
    if (coeffs != nullptr) env->ReleasePrimitiveArrayCritical(coeffsArr, coeffs, JNI_ABORT);
    if (slots != nullptr) env->ReleasePrimitiveArrayCritical(activeSlotsArr, slots, JNI_ABORT);
    return ok;
}
