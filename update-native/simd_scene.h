// One process-local scene, protected by UpdateBatch's history/lease lock.
// After prepare(), only the assigned worker writes a viewer's history and row.
#pragma once
#include <algorithm>
#include <array>
#include <memory>
#include <unordered_map>

namespace simd {
using uint = uint32_t;
using Bits = uint64_t;
using std::min;
using std::max;
using std::abs;
#include "resident/world.glsl"

struct Input {
    const uint* data;
    uint size;
    uint operator[](uint i) const {
        if (i >= size) throw std::invalid_argument("Truncated update record");
        return data[i];
    }
};

struct PlayerChanges {
    int *d, *view;
    Input words;
    static constexpr uint maskLimit = 255;
#define PLAYER
#include "resident/actors.glsl"
#undef PLAYER
};

struct NpcChanges {
    int* d;
    Input words;
    static constexpr uint maskLimit = 112;
#include "resident/actors.glsl"
};

struct Rect {
    int left, bottom, right, top;
};

// A vector comparison produces a 64-bit membership word directly. Coordinates
// and clipped build bounds fit in signed 16 bits. The lane order matches ctz.
using Compare = Bits (*)(const int16_t*, const int16_t*, Rect);
#if defined(__x86_64__)
Bits rect128(const int16_t* x, const int16_t* z, Rect r) {
    Bits mask = 0;
    auto outside = [&](unsigned j) {
        auto a = _mm_loadu_si128(reinterpret_cast<const __m128i*>(x + j));
        auto b = _mm_loadu_si128(reinterpret_cast<const __m128i*>(z + j));
        auto dx = _mm_or_si128(_mm_cmpgt_epi16(_mm_set1_epi16(r.left), a),
                               _mm_cmpgt_epi16(a, _mm_set1_epi16(r.right)));
        auto dz = _mm_or_si128(_mm_cmpgt_epi16(_mm_set1_epi16(r.bottom), b),
                               _mm_cmpgt_epi16(b, _mm_set1_epi16(r.top)));
        return _mm_or_si128(dx, dz);
    };
    for (unsigned i = 0; i < 64; i += 16)
        mask |= Bits(_mm_movemask_epi8(_mm_packs_epi16(outside(i), outside(i + 8)))) << i;
    return ~mask;
}

__attribute__((target("avx2")))
Bits rect256(const int16_t* x, const int16_t* z, Rect r) {
    Bits mask = 0;
    for (unsigned i = 0; i < 64; i += 32) {
        auto inside = [&](unsigned j) __attribute__((target("avx2"))) {
            auto a = _mm256_loadu_si256(reinterpret_cast<const __m256i*>(x + j));
            auto b = _mm256_loadu_si256(reinterpret_cast<const __m256i*>(z + j));
            auto dx = _mm256_or_si256(_mm256_cmpgt_epi16(_mm256_set1_epi16(r.left), a),
                                      _mm256_cmpgt_epi16(a, _mm256_set1_epi16(r.right)));
            auto dz = _mm256_or_si256(_mm256_cmpgt_epi16(_mm256_set1_epi16(r.bottom), b),
                                      _mm256_cmpgt_epi16(b, _mm256_set1_epi16(r.top)));
            return _mm256_or_si256(dx, dz);
        };
        auto packed = _mm256_packs_epi16(inside(i), inside(i + 16));
        mask |= Bits(uint(_mm256_movemask_epi8(_mm256_permute4x64_epi64(packed, 0xd8)))) << i;
    }
    return ~mask;
}

__attribute__((target("avx512f,avx512bw" RSPROT_EVEX)))
Bits rect512(const int16_t* x, const int16_t* z, Rect r) {
    Bits mask = 0;
    for (unsigned i = 0; i < 64; i += 32) {
        auto a = _mm512_loadu_si512(x + i), b = _mm512_loadu_si512(z + i);
        auto hit = _mm512_cmpge_epi16_mask(a, _mm512_set1_epi16(r.left)) &
                   _mm512_cmple_epi16_mask(a, _mm512_set1_epi16(r.right)) &
                   _mm512_cmpge_epi16_mask(b, _mm512_set1_epi16(r.bottom)) &
                   _mm512_cmple_epi16_mask(b, _mm512_set1_epi16(r.top));
        mask |= Bits(hit) << i;
    }
    return mask;
}
#elif defined(__aarch64__)
Bits rectNeon(const int16_t* x, const int16_t* z, Rect r) {
    const uint16x8_t weights = {1, 2, 4, 8, 16, 32, 64, 128};
    Bits mask = 0;
    for (unsigned i = 0; i < 64; i += 8) {
        auto a = vld1q_s16(x + i), b = vld1q_s16(z + i);
        auto dx = vandq_u16(vcgeq_s16(a, vdupq_n_s16(r.left)), vcleq_s16(a, vdupq_n_s16(r.right)));
        auto dz = vandq_u16(vcgeq_s16(b, vdupq_n_s16(r.bottom)), vcleq_s16(b, vdupq_n_s16(r.top)));
        mask |= Bits(vaddvq_u16(vandq_u16(weights, vandq_u16(dx, dz)))) << i;
    }
    return mask;
}
#endif

Compare comparator() {
#if defined(__x86_64__)
    if (cpu.avx512bw) return rect512;
    return cpu.avx2 ? rect256 : rect128;
#elif defined(__aarch64__)
    return rectNeon;
#endif
    throw std::runtime_error("Resident SIMD requires x64 or ARM64");
}

constexpr uint frameSize = 2048 * (528 + 40064);
struct Packet {
    uint* header;
    unsigned char *list, *start, *out;
    uint descriptors[2047], used = 0, size = 0;
    Bits pending = 0;
    unsigned int bits = 0;

    Packet(unsigned char* frame, uint row)
        : header(reinterpret_cast<uint*>(frame + row * 16)),
          list(frame + 2048 * 16 + row * 512),
          start(frame + 2048 * 528 + row * 40064), out(start) {
        header[0] = 0;
    }
    // At most 32 bits appended at once. Keep a partial word across fields.
    void put(uint n, uint value) {
        pending = (pending << n) | (value & ((Bits(1) << n) - 1));
        bits += n;
        if (bits >= 32) {
            bits -= 32;
            uint word = __builtin_bswap32(uint(pending >> bits));
            std::memcpy(out, &word, 4);
            out += 4;
        }
    }
    void align() { put((-bits) & 7, 0); }
    void skip(uint run) {
        if (run == 0) return;
        if (run == 1) put(3, 0);
        else if (run <= 32) put(8, 32 + run - 1);
        else if (run <= 256) put(11, 512 + run - 1);
        else put(14, 6144 + run - 1);
    }
    void mask(uint descriptor) {
        if (!descriptor) return;
        if (used < 2047) descriptors[used++] = descriptor;
        size += descriptor >> 24;
    }
    void finish(const int* data, uint count, uint changed) {
        align();
        while (bits) {
            bits -= 8;
            *out++ = pending >> bits;
        }
        if (count > 2047 || size + (out - start) > 29000) return;
        for (uint i = 0; i < used; ++i) {
            uint desc = descriptors[i], n = desc >> 24;
            std::memcpy(out, data + (desc & 0xffffff), n);
            out += n;
        }
        header[0] = out - start;
        header[1] = count;
        header[2] = changed;
    }
};

struct Block {
    int16_t x[64], z[64];
    int left = 0, right = 0, bottom = 0, top = 0;
    bool moved = false;
    Bits appearance = 0, active = 0, preferred = 0, levels[4] = {}, instances = 0, moving = 0, coarse = 0;
};
struct History {
    Bits high[32], quiet[32];
    uint versions[2048], prior[149], count;
};
struct Zone {
    std::vector<uint> ids;
    bool dirty = false, reorder = false;
    bool simple = true;
    int16_t x[256] = {}, z[256] = {};
    Bits unusual[4] = {};
};
struct Scene {
    Compare compare = comparator();
    std::vector<int> player, npc;
    std::unique_ptr<History[]> rows{new History[2048]};
    std::unique_ptr<unsigned char[]> outputs[2][2];
    unsigned char *players, *npcs;
    Block blocks[32]{};
    std::unordered_map<uint, Zone> zones;
    std::vector<uint> previous;
    bool joint;

    Scene() : player(instanceBase + 2048 * 65), npc(allowedBase + 65536 * 64) {}

    void reset(const uint* seed) {
        std::fill(player.begin(), player.end(), 0);
        std::fill(npc.begin(), npc.end(), 0);
        std::fill_n(blocks, 32, Block{});
        zones.clear();
        previous.clear();
        for (uint index = 0; index < 2047; ++index) {
            auto& row = rows[index];
            for (uint i = 0; i < 32; ++i) {
                Bits high = 0, quiet = 0;
                for (uint j = 0; j < 64; ++j) {
                    uint id = 64 * i + j, value = seed[index * 2048 + id];
                    high |= Bits(value & 1) << j;
                    quiet |= Bits((value >> 1) & 1) << j;
                    row.versions[id] = value >> 2;
                }
                row.high[i] = high;
                row.quiet[i] = quiet;
            }
            const uint* list = seed + 2048 * 2048 + index * 150;
            row.count = joint ? min(list[0], 149u) : 0;
            for (uint i = 0; i < row.count; ++i) row.prior[i] = list[i+1] & 65535;
        }
    }

    void updatePlayer(uint id) {
        auto& block = blocks[id / 64];
        auto a = player.data() + id * 24;
        uint lane = id & 63;
        block.moved |= block.x[lane] != a[0] || block.z[lane] != a[1];
        block.x[lane] = a[0];
        block.z[lane] = a[1];
        Bits bit = Bits(1) << lane;
        auto set = [bit](Bits& word, bool flag) { word = flag ? word | bit : word & ~bit; };
        for (int l = 0; l < 4; ++l) set(block.levels[l], a[2] == l);
        set(block.active, a[9] & 3);
        set(block.preferred, (a[9] & 3) == 1);
        set(block.instances, a[9] & 4);
        set(block.moving, a[10] || a[17]);
        set(block.coarse, a[13]);
        set(block.appearance, a[16]);
    }

    Bits arrival(uint id) const {
        return (Bits(uint(npc[npcMasks + id * 64 + 30]) >> 8) << 32) | uint(npc[npcBase + id * 12 + 11]);
    }

    bool prepare(Input input, const uint* seed, uint slot) {
        uint pc = input[0], nc = input[1] & 65535;
        joint = (input[1] >> 31) == 0;
        if (slot > 1 || pc >= 2048 || 2+pc*16+nc*12 > input.size)
            throw std::invalid_argument("Invalid scene counts");
        if (seed) reset(seed);
        for (auto& ptr : outputs[slot]) if (!ptr) ptr.reset(new unsigned char[frameSize]);
        players = outputs[slot][0].get();
        npcs = outputs[slot][1].get();
        PlayerChanges p{player.data(), npc.data(), input};
        uint at = 2;
        for (uint i = 0; i < pc; ++i, at += 16) {
            uint id = input[at];
            if (!id || id >= 2048 || input[at+14] > 144 || (input[at+1] >> 26) > 9) return false;
            p.applyActor(at);
            updatePlayer(id);
        }
        for (auto& b : blocks) {
            if (!b.moved) continue;
            auto x = std::minmax_element(b.x, b.x + 64), z = std::minmax_element(b.z, b.z + 64);
            b.left = *x.first;
            b.right = *x.second;
            b.bottom = *z.first;
            b.top = *z.second;
            b.moved = false;
        }
        if (!joint) return true;
        for (uint id : previous) {
            int* a = npc.data() + npcBase + id * 12;
            a[4] = a[7] = a[8] = 0;
            a[5] = a[6] = 1;
            a[9] = npc[npcMasks + id * 64 + 31];
        }
        previous.clear();
        NpcChanges n{npc.data(), input};
        std::vector<uint> dirty;
        for (uint i = 0; i < nc; ++i, at += 12) {
            uint id = input[at];
            if (id >= 65535) return false;
            auto a = npc.data() + npcBase + id * 12;
            uint old = a[10];
            Bits order = arrival(id);
            bool deleted = (input[at + 8] & 0x80000000u) != 0;
            if (!deleted) {
                n.applyActor(at);
                previous.push_back(id);
            }
            uint k = deleted ? 0 : key(a[0] >> 3, a[1] >> 3, a[2]);
            if (old && old != k) {
                auto& zone = zones.at(old);
                auto& ids = zone.ids;
                auto pos = std::find(ids.begin(), ids.end(), id);
                if (pos == ids.end()) return false;
                ids.erase(pos);
                if (!zone.dirty) dirty.push_back(old);
                zone.dirty = true;
            }
            if (deleted) { a[10] = 0; continue; }
            auto& zone = zones[k];
            if (!zone.dirty) dirty.push_back(k);
            zone.dirty = true;
            if (old != k) {
                zone.reorder = true;
                a[10] = k;
                zone.ids.push_back(id);
            } else if (order != arrival(id)) zone.reorder = true;
        }
        for (uint k : dirty) {
            auto& zone = zones.at(k);
            auto& ids = zone.ids;
            if (ids.empty()) { zones.erase(k); continue; }
            if (ids.size() > 256) return false;
            if (zone.reorder) {
                std::sort(ids.begin(), ids.end(), [&](uint a, uint b) { return arrival(a) < arrival(b); });
                zone.reorder = false;
            }
            zone.simple = true;
            std::fill_n(zone.unusual, 4, 0);
            for (uint i = 0; i < ids.size(); ++i) {
                uint id = ids[i];
                auto a = npc.data() + npcBase + id * 12;
                zone.x[i] = a[0];
                zone.z[i] = a[1];
                if (a[3] != 15 || (npc[npcMasks + id*64 + 30] & 255) != 1)
                    zone.unusual[i / 64] |= Bits(1) << (i & 63);
                if (zone.unusual[i / 64] || a[4]) zone.simple = false;
            }
            zone.dirty = false;
        }
        return true;
    }

    static Rect bounds(const int* v, int x, int z, int radius) {
        radius = std::clamp(radius, -1, 16383);
        return {max(v[3], x-radius), max(v[4], z-radius), min(v[5], x+radius), min(v[6], z+radius)};
    }

    void renderPlayers(uint viewer, History& row) const {
#if defined(__x86_64__)
        if (cpu.popcnt) return renderWithPopcount(viewer, row);
#endif
        encodePlayers(viewer, row);
    }

#if defined(__x86_64__)
    __attribute__((target("popcnt")))
    void renderWithPopcount(uint viewer, History& row) const { encodePlayers(viewer, row); }
#endif

    __attribute__((always_inline))
    void encodePlayers(uint viewer, History& row) const {
        Packet packet(players, viewer - 1);
        const auto* d = player.data();
        auto v = d + viewer * 24;
        int x = v[0], z = v[1], level = v[2];
        if (v[9] & 4) {
            int center = d[instanceBase + viewer * 65];
            x = center & 16383;
            z = (center >> 14) & 16383;
            level = center >> 28;
        }
        if (level < 0 || level > 3) return;
        Rect normal = bounds(v, x, z, v[7]), priority = bounds(v, x, z, v[8]);
        Bits high[32], quiet[32], events[32];
        uint changed = 0, stationary = 0, count = 0, special = v[23] - 1;
        for (uint i = 0; i < 32; ++i) {
            const auto& b = blocks[i];
            Bits preferred = b.preferred;
            if (special / 64 == i) preferred |= Bits(1) << (special & 63);
            auto visible = [&](Bits targets, int radius, Rect r) -> Bits {
                if (!targets || radius == 2147483647) return targets;
                Bits root = targets & ~b.instances & b.levels[level];
                Bits result = 0;
                if (root && b.left <= r.right && b.right >= r.left && b.bottom <= r.top && b.top >= r.bottom)
                    result = root & compare(b.x, b.z, r);
                for (Bits ids = targets & b.instances; ids; ids &= ids - 1) {
                    uint id = i * 64 + __builtin_ctzll(ids);
                    if (uint(d[instanceBase + id * 65 + 1 + viewer / 32]) & (1u << (viewer & 31)))
                        result |= ids & -ids;
                }
                return result;
            };
            Bits now = visible(b.active & preferred, v[8], priority) |
                       visible(b.active & ~preferred, v[7], normal);
            if (viewer / 64 == i) now |= Bits(1) << (viewer & 63);
            Bits old = row.high[i];
            Bits emit = (old & (~now | b.moving)) | (~old & (now | b.coarse));
            if (i == viewer / 64 && !v[10] && ((v[17] == 0) != (v[21] == 0)))
                emit ^= old & (Bits(1) << (viewer & 63));
            events[i] = emit;
            high[i] = now;
            quiet[i] = (~emit | (now & ~old)) & (i ? ~Bits(0) : ~Bits(1));
            count += __builtin_popcountll(now);
            if (old != now || (now & b.appearance)) changed |= 1u << i;
            if (row.quiet[i] != quiet[i]) stationary |= 1u << i;
        }
        if (count > 2047) return;

        // Skip whole stretches of inactive actors with one population count.
        // Preserve the four pass boundaries and their independent byte padding.
        for (uint pass = 0; pass < 4; ++pass) {
            uint skipped = 0;
            for (uint i = 0; i < 32; ++i) {
                Bits selected = (pass < 2 ? row.high[i] : ~row.high[i]) &
                                (pass == 1 || pass == 2 ? row.quiet[i] : ~row.quiet[i]);
                if (!i) selected &= ~Bits(1);
                for (Bits emit = selected & events[i]; emit; emit &= emit - 1) {
                    Bits bit = emit & -emit;
                    skipped += __builtin_popcountll(selected & (bit - 1));
                    selected &= ~(bit | (bit - 1));
                    packet.skip(skipped);
                    skipped = 0;
                    uint id = i * 64 + __builtin_ctzll(emit);
                    const auto* a = d + id * 24;
                    bool visible = high[i] & bit;
                    uint mask = 0;
                    if (visible) {
                        auto& version = row.versions[id];
                        bool stale = uint(a[15]) > version;
                        uint variant = pass < 2 ? (viewer == id ? 4 : 0) :
                                       (stale ? (version ? 5 : 3) : (version ? 2 : 1));
                        mask = a[17 + variant];
                        if (a[16] || (pass >= 2 && stale)) version = a[15];
                    }
                    if (pass < 2 && visible) {
                        packet.put(2, mask ? 3 : 2);
                        if (a[10] > 32) packet.put(a[10] - 32, a[12]);
                        packet.put(std::clamp(a[10], 2, 32), a[11]);
                    } else if (pass < 2 || visible) {
                        packet.put(visible ? 3 : 4, visible ? 4 : 8);
                        packet.put(1, a[13] != 0);
                        packet.put(a[13], a[14]);
                        if (visible) packet.put(27, ((a[0] & 8191) << 14) | ((a[1] & 8191) << 1) | (mask != 0));
                    } else {
                        packet.put(1, 1);
                        packet.put(a[13], a[14]);
                    }
                    packet.mask(mask);
                }
                skipped += __builtin_popcountll(selected);
            }
            packet.skip(skipped);
            packet.align();
        }
        if (changed) {
            std::memcpy(row.high, high, sizeof high);
            std::memcpy(packet.list, high, sizeof high);
        }
        packet.header[3] = stationary;
        if (stationary) {
            std::memcpy(row.quiet, quiet, sizeof quiet);
            std::memcpy(packet.list + 256, quiet, sizeof quiet);
        }
        packet.finish(d, count, changed);
    }

    static void addNpc(Packet& packet, const int* v, const int* a, const int* meta, uint id, uint mask) {
        uint type = uint(meta[0]) >> 8, cycle = meta[1];
        uint tag = type < 4096 ? 0 : type < 16384 ? 1 : type < 131072 ? 2 : 3;
        uint width = tag == 0 ? 12 : tag == 1 ? 14 : tag == 2 ? 17 : 24;
        packet.put(16, id);
        packet.put(width + 2, (tag << width) | type);
        packet.put(12, (a[5] << 11) | ((mask != 0) << 10) | ((meta[0] & 7) << 7) |
                       (((a[0]-v[0]) & 63) << 1) | (cycle != 0));
        if (cycle) {
            uint kind = cycle < 262144 ? 0 : cycle < 524288 ? 1 : cycle < 1048576 ? 2 : 3;
            packet.put(2, kind);
            packet.put(kind == 3 ? 32 : 18 + kind, cycle);
        }
        packet.put(6, a[1] - v[1]);
    }

    // A retained NPC packet carries no position deltas. If an entire search
    // window was visible, prove the next viewer sees the same complete set
    // and has the same ordered history before reusing the already encoded row.
    struct NpcCache {
        uint zone = 0;
        Rect extent{};
        const History* history = nullptr;
        const unsigned char* bytes = nullptr;
        uint size = 0;
    };

    void renderNpcs(uint viewer, History& row, NpcCache& cache) const {
        Packet packet(npcs, viewer - 1);
        const auto* d = npc.data();
        auto v = d + viewer * 12;
        int cx = v[0] >> 3, cz = v[1] >> 3;
        uint cell = key(cx, cz, v[2]);
        Rect r = bounds(v, v[0], v[1], min(31, max(v[7], 15)));
        auto& area = cache.extent;
        if (cache.zone == cell && !v[8] && r.left <= area.left && r.bottom <= area.bottom &&
            r.right >= area.right && r.top >= area.top && row.count == cache.history->count &&
            !std::memcmp(row.prior, cache.history->prior, row.count * 4)) {
            std::memcpy(packet.start, cache.bytes, cache.size);
            packet.header[0] = cache.size;
            packet.header[1] = row.count;
            packet.header[2] = 0;
            return;
        }
        // Reuse a sparse reverse map without clearing 64 KiB per observer.
        static thread_local uint8_t rank[65536];
        for (uint i = 0; i < row.count; ++i) rank[row.prior[i]] = i + 1;
        struct Clear {
            const History& row;
            ~Clear() { for (uint i = 0; i < row.count; ++i) rank[row.prior[i]] = 0; }
        } clear{row};
        bool simple = !v[8];
        uint selected[149], used = 0, replace = 0, candidates = 0;
        for (int x = max(0, cx-3); x <= min(2047, cx+3); ++x) {
            for (int z = max(0, cz-3); z <= min(2047, cz+3); ++z) {
                auto found = zones.find(key(x, z, v[2]));
                if (found == zones.end()) continue;
                const auto& zone = found->second;
                simple &= zone.simple;
                uint size = zone.ids.size();
                candidates += size;
                if (candidates > 1024) return;
                for (uint i = 0; i < size; i += 64) {
                    Bits matches = compare(zone.x + i, zone.z + i, r) & (~Bits(0) >> (64 - min(64u, size-i)));
                    for (Bits special = zone.unusual[i/64]; special; special &= special - 1) {
                        uint id = zone.ids[i + __builtin_ctzll(special)];
                        auto a = d + npcBase + id * 12;
                        int radius = min(31, max(a[3] & 255, v[7]));
                        int footprint = d[npcMasks + id * 64 + 30] & 255;
                        int dx = v[0]-a[0], dz = v[1]-a[1];
                        bool hit = footprint && min(dx, dz) >= -radius && max(dx, dz) <= min(31, radius+footprint-1) &&
                                   a[0] >= v[3] && a[1] >= v[4] && a[0] <= v[5] && a[1] <= v[6];
                        if (hit && (a[3] & 256))
                            hit = uint(d[allowedBase + id*64 + viewer/32]) & (1u << (viewer & 31));
                        if (hit) matches |= special & -special;
                        else matches &= ~(special & -special);
                    }
                    for (; matches; matches &= matches-1) {
                        uint id = zone.ids[i + __builtin_ctzll(matches)];
                        if (used < 149) selected[used++] = id;
                        else if (rank[id]) {
                            while (replace < 149 && rank[selected[replace]]) ++replace;
                            if (replace < 149) selected[replace++] = id;
                        }
                    }
                }
            }
        }
        uint processed = 0;
        bool keep[150]{};
        Bits removed[3]{}, added[3]{};
        for (uint i = 0; i < row.count; ++i) removed[i/64] |= Bits(1) << (i & 63);
        for (uint i = 0; i < used; ++i) {
            uint id = selected[i], old = rank[id];
            if (!old || (d[npcBase + id * 12 + 4] & 2)) continue;
            removed[(old-1)/64] &= ~(Bits(1) << ((old-1) & 63));
            if (!v[8] && !d[npcBase + id * 12 + 4]) {
                keep[old] = true;
                processed = max(processed, old);
            }
        }
        packet.put(8, processed);
        uint next[149], count = 0;
        for (uint i = 0; i < processed; ++i) {
            if (!keep[i+1]) { packet.put(3, 7); continue; }
            uint id = row.prior[i];
            next[count++] = id;
            auto a = d + npcBase + id * 12;
            uint width = a[6], steps = a[7], mask = a[8], flag = mask != 0;
            uint code = width == 11 ? (13u<<7)|(steps<<1)|flag :
                        width == 8 ? (12u<<4)|((steps>>3)<<1)|flag :
                        width == 7 ? (5u<<4)|((steps>>3)<<1)|flag :
                        width == 3 ? 4u : 0u;
            packet.put(width, code);
            packet.mask(mask);
        }
        for (uint i = 0; i < used; ++i) {
            uint id = selected[i];
            if (keep[rank[id]]) continue;
            if (!rank[id] || (d[npcBase + id * 12 + 4] & 2)) added[count/64] |= Bits(1) << (count & 63);
            next[count++] = id;
            auto a = d + npcBase + id * 12;
            addNpc(packet, v, a, d + npcMasks + id * 64 + 28, id, a[9]);
            packet.mask(a[9]);
        }
        if (packet.used) packet.put(16, 65535);
        bool changed = added[0] || added[1] || added[2] || row.count != count ||
                       std::memcmp(row.prior, next, count * 4);
        if (changed) {
            for (uint i = 0; i < row.count; ++i) rank[row.prior[i]] = 0;
            row.count = count;
            for (uint i = 0; i < count; ++i) {
                row.prior[i] = next[i];
                uint16_t id = next[i];
                std::memcpy(packet.list + i * 2, &id, 2);
            }
            std::memcpy(packet.list + 320, removed, sizeof removed);
            std::memcpy(packet.list + 344, added, sizeof added);
        }
        packet.finish(d, count, changed);
        if (simple && !changed && candidates == count && packet.header[0]) {
            cache = {cell, {16384, 16384, 0, 0}, &row, packet.start, packet.header[0]};
            for (uint i = 0; i < count; ++i) {
                auto a = d + npcBase + row.prior[i] * 12;
                area.left = min(area.left, a[0]);
                area.bottom = min(area.bottom, a[1]);
                area.right = max(area.right, a[0]);
                area.top = max(area.top, a[1]);
            }
        }
    }
};

Scene& scene() {
    static Scene result;
    return result;
}
} // namespace simd

extern "C" JNIEXPORT jboolean JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_beginSimdV4(JNIEnv* env, jobject, jobject input, jint bytes,
                                                       jobject seed, jint slot) {
    try {
        auto data = static_cast<const uint32_t*>(address(env, input, bytes));
        auto history = seed ? static_cast<const uint32_t*>(address(env, seed, 2048 * (2048+150) * 4)) : nullptr;
        return simd::scene().prepare({data, uint32_t(bytes) / 4}, history, slot);
    } catch (const std::exception& e) {
        fail(env, e);
        return false;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_renderSimd(JNIEnv* env, jobject, jint start, jint end) {
    try {
        auto& state = simd::scene();
        if (start < 1 || end > 2048 || start > end || !state.players)
            throw std::invalid_argument("Invalid viewer range");
        simd::Scene::NpcCache cache;
        for (int i = start; i < end; ++i) {
            if (!state.player[i*24+23]) continue;
            auto& row = state.rows[i-1];
            state.renderPlayers(i, row);
            if (state.joint) state.renderNpcs(i, row, cache);
        }
    } catch (const std::exception& e) {
        fail(env, e);
    }
}

extern "C" JNIEXPORT jobject JNICALL
Java_net_rsprot_protocol_update_NativeUpdates_simdFrame(JNIEnv* env, jobject, jint slot, jboolean npcs) {
    try {
        if (slot < 0 || slot > 1) throw std::invalid_argument("Invalid frame slot");
        auto ptr = simd::scene().outputs[slot][npcs != 0].get();
        if (!ptr) throw std::invalid_argument("Missing SIMD frame");
        return env->NewDirectByteBuffer(ptr, simd::frameSize);
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    }
}
