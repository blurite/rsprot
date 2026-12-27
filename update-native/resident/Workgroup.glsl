// All invocations must participate. Set ISPC_GROUP_SIZE to the local X size
// (a multiple of 32). Address data with ISPC_LANE in both variants.
#ifndef ISPC_GROUP_SIZE
#define ISPC_GROUP_SIZE 128
#endif
#ifndef ISPC_SCAN_TYPE
#define ISPC_SCAN_TYPE uvec4
#endif
#ifdef ISPC_FULL32
#extension GL_KHR_shader_subgroup_basic : require
#extension GL_KHR_shader_subgroup_arithmetic : require
#extension GL_KHR_shader_subgroup_shuffle_relative : require
#define ISPC_LANE (gl_SubgroupID*32u+gl_SubgroupInvocationID)
#define ISPC_SCRATCH (ISPC_GROUP_SIZE/32)
#else
#define ISPC_LANE gl_LocalInvocationID.x
#define ISPC_SCRATCH ISPC_GROUP_SIZE
#endif
shared ISPC_SCAN_TYPE ispcSums[ISPC_SCRATCH];

// Exclusive prefix plus the inclusive total, with wrapping uint arithmetic.
ISPC_SCAN_TYPE ispcExclusiveSum(ISPC_SCAN_TYPE v, out ISPC_SCAN_TYPE total) {
#ifdef ISPC_FULL32
    ISPC_SCAN_TYPE off=subgroupExclusiveAdd(v);
    if(gl_SubgroupInvocationID==31) ispcSums[gl_SubgroupID]=off+v;
    barrier();
    total=ISPC_SCAN_TYPE(0);
    for(uint s=0;s<ISPC_SCRATCH;s++) {
        if(s<gl_SubgroupID) off+=ispcSums[s];
        total+=ispcSums[s];
    }
#else
    uint i=ISPC_LANE;
    ispcSums[i]=v;
    barrier();
    for(uint step=1;step<ISPC_GROUP_SIZE;step*=2) {
        ISPC_SCAN_TYPE prev=i<step ? ISPC_SCAN_TYPE(0) : ispcSums[i-step];
        barrier();
        ispcSums[i]+=prev;
        barrier();
    }
    total=ispcSums[ISPC_GROUP_SIZE-1];
    ISPC_SCAN_TYPE off=ispcSums[i]-v;
#endif
    barrier();
    return off;
}

#ifdef ISPC_SEGMENTED_CARRY
shared uint ispcTails[ISPC_SCRATCH];
// Sum preceding suffixes back through the closest reset lane, inclusive.
// Each segment must fit in 31 bits. A reset lane contributes its suffix
// to the next lane, while still receiving the previous segment's carry.
uint ispcExclusiveCarry(uint suffix, bool reset) {
    uint acc=suffix|(uint(reset)<<31);
#ifdef ISPC_FULL32
    for(uint step=1;step<32;step*=2) {
        uint prev=subgroupShuffleUp(acc,step);
        if(gl_SubgroupInvocationID>=step && acc<0x80000000u) acc+=prev;
    }
    if(gl_SubgroupInvocationID==31) ispcTails[gl_SubgroupID]=acc;
    uint prev=subgroupShuffleUp(acc,1);
    uint carry=gl_SubgroupInvocationID==0 ? 0 : prev;
    barrier();
    for(uint s=gl_SubgroupID;s>0 && carry<0x80000000u;s--) carry+=ispcTails[s-1];
#else
    uint i=ISPC_LANE;
    ispcTails[i]=acc;
    barrier();
    for(uint step=1;step<ISPC_GROUP_SIZE;step*=2) {
        uint prev=i<step ? 0 : ispcTails[i-step];
        barrier();
        if(acc<0x80000000u) acc+=prev;
        ispcTails[i]=acc;
        barrier();
    }
    uint carry=i==0 ? 0 : ispcTails[i-1];
#endif
    barrier();
    return carry&0x7fffffffu;
}
#endif
