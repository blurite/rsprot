#include <jni.h>
#include "cpu_features.h"
#include <cstdint>
#include <cstring>
#include <stdexcept>
#include <string>
#include <vector>
#if defined(__x86_64__)
#include <immintrin.h>
#elif defined(__aarch64__)
#include <arm_neon.h>
#endif
#ifdef WITH_VULKAN
#include "gpu.h"
#endif

namespace {
struct Field {
    uint32_t value;
    uint32_t end;
};

// Fields may share a word. Vectorize alignment, then merge in order to avoid
// conflicting scatter stores. Word zero is a sentinel for the first field.
inline void merge(uint32_t* words, uint32_t bytes, uint32_t end, uint64_t aligned) {
    if (!end || end > bytes * 8u) throw std::invalid_argument("Invalid field end");
    const auto i = (end - 1) >> 5;
    words[i] |= aligned >> 32;
    words[i + 1] |= uint32_t(aligned);
}

using Kernel = int (*)(const Field*, int, uint32_t*, uint32_t);
Kernel kernel = nullptr;

#if defined(__x86_64__)
// Baseline for x64 VMs that mask AVX. Each SSE2 shift uses its own count.
int sse2(const Field* fields, int count, uint32_t* words, uint32_t bytes) {
    for (int i = 0; i < count; ++i) {
        auto value = _mm_cvtsi64_si128(fields[i].value);
        auto shift = _mm_cvtsi32_si128(-fields[i].end & 31);
        merge(words, bytes, fields[i].end, _mm_cvtsi128_si64(_mm_sll_epi64(value, shift)));
    }
    return count;
}

__attribute__((target("avx2")))
int avx2(const Field* fields, int count, uint32_t* words, uint32_t bytes) {
    int i = 0;
    for (; i + 4 <= count; i += 4) {
        auto row = _mm256_loadu_si256(reinterpret_cast<const __m256i*>(fields + i));
        auto end = _mm256_srli_epi64(row, 32);
        auto shift = _mm256_and_si256(_mm256_sub_epi64(_mm256_setzero_si256(), end), _mm256_set1_epi64x(31));
        auto values = _mm256_and_si256(row, _mm256_set1_epi64x(0xffffffff));
        alignas(32) uint64_t lanes[4];
        _mm256_store_si256(reinterpret_cast<__m256i*>(lanes), _mm256_sllv_epi64(values, shift));
        for (int k = 0; k < 4; ++k) merge(words, bytes, fields[i + k].end, lanes[k]);
    }
    return i;
}

__attribute__((target("avx512f" RSPROT_EVEX)))
int avx512(const Field* fields, int count, uint32_t* words, uint32_t bytes) {
    int i = 0;
    for (; i + 8 <= count; i += 8) {
        auto row = _mm512_loadu_si512(fields + i);
        auto end = _mm512_maskz_srli_epi64(0xff, row, 32);
        auto shift = _mm512_and_si512(_mm512_sub_epi64(_mm512_setzero_si512(), end), _mm512_set1_epi64(31));
        auto values = _mm512_and_si512(row, _mm512_set1_epi64(0xffffffff));
        alignas(64) uint64_t lanes[8];
        _mm512_store_si512(lanes, _mm512_maskz_sllv_epi64(0xff, values, shift));
        for (int k = 0; k < 8; ++k) merge(words, bytes, fields[i + k].end, lanes[k]);
    }
    return i;
}
#elif defined(__aarch64__)
int neon(const Field* fields, int count, uint32_t* words, uint32_t bytes) {
    int i = 0;
    for (; i + 2 <= count; i += 2) {
        auto row = vld1q_u64(reinterpret_cast<const uint64_t*>(fields + i));
        auto end = vshrq_n_u64(row, 32);
        auto shift = vandq_u64(vsubq_u64(vdupq_n_u64(0), end), vdupq_n_u64(31));
        auto values = vandq_u64(row, vdupq_n_u64(0xffffffff));
        auto lanes = vshlq_u64(values, vreinterpretq_s64_u64(shift));
        merge(words, bytes, fields[i].end, vgetq_lane_u64(lanes, 0));
        merge(words, bytes, fields[i + 1].end, vgetq_lane_u64(lanes, 1));
    }
    return i;
}
#endif

void* address(JNIEnv* env, jobject buffer, int64_t required) {
    auto ptr = env->GetDirectBufferAddress(buffer);
    if (!ptr || required <= 0 || env->GetDirectBufferCapacity(buffer) < required)
        throw std::invalid_argument("Invalid update buffer");
    return ptr;
}

void fail(JNIEnv* env, const std::exception& e) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), e.what());
}
} // namespace

#include "simd_scene.h"

extern "C" JNIEXPORT jstring JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_initialize(JNIEnv* env, jobject, jboolean gpu) {
    try {
        const char* name = nullptr;
        if (gpu) {
#ifdef WITH_VULKAN
            name = device().name;
#else
            throw std::runtime_error("Rebuild rsprot_updates with Vulkan enabled");
#endif
        } else {
#if defined(__x86_64__)
            if (cpu.avx512f) {
                kernel = avx512;
                name = "AVX-512F";
            } else if (cpu.avx2) {
                kernel = avx2;
                name = "AVX2";
            } else {
                kernel = sse2;
                name = "SSE2";
            }
#elif defined(__aarch64__)
            kernel = neon;
            name = "NEON";
#endif
            if (!name) throw std::runtime_error("SIMD requires x64 or ARM64");
        }
        return env->NewStringUTF(name);
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_pack(JNIEnv* env, jobject, jobject input, jint count,
                                                  jobject output, jint bytes) {
    try {
        if (!kernel || bytes <= 0 || bytes > 1048576 || count > bytes * 8)
            throw std::invalid_argument("Invalid SIMD stream");
        auto fields = static_cast<const Field*>(address(env, input, int64_t(count) * 8));
        auto out = address(env, output, bytes);
        thread_local std::vector<uint32_t> words;
        words.assign(1 + (bytes + 3) / 4, 0);
        int i = kernel(fields, count, words.data(), bytes);
        for (; i < count; ++i) {
            auto field = fields[i];
            merge(words.data(), bytes, field.end, uint64_t(field.value) << (-field.end & 31));
        }
        for (size_t w = 1; w < words.size(); ++w) words[w] = __builtin_bswap32(words[w]);
        std::memcpy(out, words.data() + 1, bytes);
    } catch (const std::exception& e) {
        fail(env, e);
    }
}

#ifdef WITH_VULKAN
extern "C" JNIEXPORT void JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_submit(JNIEnv* env, jobject, jobject input, jint rows, jobject output) {
    try {
        auto src = static_cast<const uint32_t*>(address(env, input, Gpu::inputBytes));
        auto dst = address(env, output, Gpu::outputBytes);
        device().submit(src, rows, dst);
    } catch (const std::exception& e) {
        fail(env, e);
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_render(JNIEnv* env, jobject, jobject input, jint bytes, jint rows, jint frame) {
    try {
        auto src = static_cast<const uint32_t*>(address(env, input, Gpu::inputBytes));
        void* memory = device().stable(src, bytes, rows, frame);
        return env->NewDirectByteBuffer(memory, 4096 * (8192 + 4));
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_residentV4(JNIEnv* env, jobject, jobject input, jint bytes,
                                                      jint players, jint npcs, jobject seed, jint slot) {
    try {
        auto src = static_cast<const uint32_t*>(address(env, input, Gpu::inputBytes));
        auto history = seed ? address(env, seed, Gpu::playerBytes + Gpu::npcBytes) : nullptr;
        void* memory = device().resident(src, bytes, players, npcs, history, slot);
        return env->NewDirectByteBuffer(memory, Gpu::frameBytes);
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_npcFrame(JNIEnv* env, jobject, jint slot) {
    try {
        return env->NewDirectByteBuffer(device().npcFrame(slot), Gpu::frameBytes);
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    }
}
#endif
