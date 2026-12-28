// One workgroup owns a viewer. Each field has an exclusive bit range. OR
// permits adjacent writers to share a word, including unaligned boundaries.
#ifndef ISPC_GROUP_SIZE
#define ISPC_GROUP_SIZE 128
#endif
#include "Workgroup.glsl"
#define lane ISPC_LANE
#define prefix ispcExclusiveSum
layout(local_size_x=ISPC_GROUP_SIZE) in;
layout(binding=0,std430) readonly buffer Snapshot { int d[]; };
layout(binding=1,std430) buffer History { uint state[]; };
layout(binding=2,std430) writeonly buffer Result { uint rows[]; };
// Interleave eight blocks without assuming dense actor IDs. For 2047
// workgroups the omitted last slot maps to itself.
#ifdef PLAYER
#define viewerIndex ((gl_WorkGroupID.x%8u)*256u+gl_WorkGroupID.x/8u)
#else
#define viewerIndex gl_WorkGroupID.x
#endif
#define viewer (viewerIndex+1u)
shared uint packet[2048];
shared uint members[254];
#ifdef PLAYER
#define MAX_MASKS 1280
#define MAX_MEMBERS 2047
#else
#define MAX_MASKS 508
#define MAX_MEMBERS 508
#endif
shared uint masks[MAX_MASKS], starts[MAX_MASKS];

void beginRow() {
    for(uint i=lane;i<2048;i+=ISPC_GROUP_SIZE) packet[i]=0;
#ifndef PLAYER
    for(uint i=lane;i<254;i+=ISPC_GROUP_SIZE) members[i]=0;
#endif
    barrier();
}
void member(uint index, uint id) {
    if(index<508) atomicOr(members[index/2],id<<((index&1)*16));
}
bool inRange(uint v, uint a, int radius) {
    int x=d[a], z=d[a+1];
    return d[a+2]==d[v+2] && max(abs(x-d[v]),abs(z-d[v+1]))<=radius &&
           x>=d[v+3] && z>=d[v+4] && x<=d[v+5] && z<=d[v+6];
}
// Exclusive offsets and inclusive workgroup totals. Components count
// bitstream bits, extended bytes, extended blocks and published members.
void put(inout uint bit, uint n, uint val) {
    if(n==0) return;
    uint i=bit>>5, rem=32-(bit&31);
    val &= 0xffffffffu>>(32-n);
    if(i<2048) atomicOr(packet[i],n<=rem ? val<<(rem-n) : val>>(n-rem));
    if(n>rem && i+1<2048) atomicOr(packet[i+1],val<<(32+rem-n));
    bit+=n;
}
void addMask(inout uvec4 at, uint desc) {
    if(desc==0) return;
    if(at.z<MAX_MASKS) {
        masks[at.z]=desc;
        starts[at.z]=at.y;
    }
    at.y+=desc>>24;
    at.z++;
}
uint swapBytes(uint x) {
    uint t=((x&0xff00ffu)<<8)|((x>>8)&0xff00ffu);
    return (t<<16)|(t>>16);
}
#define listBase (2048u*4u+viewerIndex*128u)
void publish(uvec4 total, uint changedLists) {
    barrier();
    uint header=(total.x+7)/8;
    uint bytes=header+total.y;
    // Contiguous validation headers, optional lists, then 128-byte aligned
    // packet starts. Each warp writes a full cache line at a time.
    uint base=viewerIndex*4u;
    uint payload=2048u*132u+viewerIndex*10016u;
    if(lane==0) {
        rows[base]=total.w<=MAX_MEMBERS && bytes<=29000 && header<=8192 && total.z<=MAX_MASKS ? bytes : 0xffffffffu;
        rows[base+1]=total.w;
        rows[base+2]=changedLists;
    }
#ifndef PLAYER
    if(changedLists!=0)
        for(uint i=lane;i<min(75u,(total.w+1)/2);i+=ISPC_GROUP_SIZE) rows[listBase+i]=members[i];
#endif
    // Keep shared memory bounded even on resize ticks with 20+ KiB of
    // appearance data. A descriptor may straddle two transfer windows.
    for(uint window=0;window<min(bytes,40000u);window+=8192) {
        if(window!=0) {
            barrier();
            for(uint i=lane;i<2048;i+=ISPC_GROUP_SIZE) packet[i]=0;
            barrier();
        }
        for(uint i=lane;i<min(total.z,uint(MAX_MASKS));i+=ISPC_GROUP_SIZE) {
            uint dest=header+starts[i], size=masks[i]>>24, src=masks[i]&0xffffff;
            if(dest+size<=window || dest>=window+8192) continue;
            uint j=dest<window ? window-dest : 0;
            uint at=8*(dest+j-window);
            if((j&3)!=0) {
                uint n=min(size-j,4-(j&3));
                put(at,n*8,swapBytes(uint(d[src+j/4])>>((j&3)*8))>>(32-n*8));
                j+=n;
            }
            for(;j<size && dest+j<window+8192;j+=4) {
                uint n=min(4,size-j)*8;
                put(at,n,swapBytes(uint(d[src+j/4]))>>(32-n));
            }
        }
        barrier();
        for(uint i=lane;i<min(2048u,(min(bytes,40000u)-window+3)/4);i+=ISPC_GROUP_SIZE)
            rows[payload+window/4+i]=swapBytes(packet[i]);
    }
}
