#pragma once
#if defined(__x86_64__)
#include <cpuid.h>
#if defined(__clang__) && __clang_major__ >= 19
#define RSPROT_EVEX ",evex512"
#else
#define RSPROT_EVEX ""
#endif

namespace {
// Check OS context switching as well as hardware support. This also works
// with Clang targets which do not provide GCC's __cpu_model runtime.
struct CpuFeatures {
    bool avx2 = false, avx512f = false, avx512bw = false, popcnt = false;
    CpuFeatures() {
        unsigned a, b, c, d;
        if (!__get_cpuid(1, &a, &b, &c, &d)) return;
        popcnt = (c & (1u << 23)) != 0;
        if (!(c & (1u << 27)) || !(c & (1u << 28))) return;
        unsigned xcr, high;
        __asm__ volatile("xgetbv" : "=a"(xcr), "=d"(high) : "c"(0));
        if ((xcr & 6) != 6 || !__get_cpuid_count(7, 0, &a, &b, &c, &d)) return;
        avx2 = (b & (1u << 5)) != 0;
        avx512f = avx2 && (xcr & 0xe6) == 0xe6 && (b & (1u << 16));
        avx512bw = avx512f && (b & (1u << 30));
    }
};
const CpuFeatures cpu;
} // namespace
#endif
