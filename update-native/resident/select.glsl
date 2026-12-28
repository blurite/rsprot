// GPU-resident zone traversal and stable priority selection. Keep the same
// order as RSProt's nested x/z loops and first-minimum replacement queue.
#include "world.glsl"
shared uint offsets[50], cells[49], slots[149];
shared uint compacted[1024];
void selectMembers(uint v) {
    uint x=lane/7, z=lane%7;
    uint size=0;
    if(lane<49) {
        int cx=(d[v]>>3)+int(x)-3, cz=(d[v+1]>>3)+int(z)-3;
        uint k=key(cx,cz,d[v+2]), b=cell(k,0);
        for(uint j=1;j<64 && d[b]!=0 && uint(d[b])!=k;j++) b=cell(k,j);
        if(cx>=0 && cz>=0 && cx<2048 && cz<2048 && uint(d[b])==k) size=uint(d[b+1]);
        cells[lane]=b+4;
    }
    uvec4 total;
    uint first=prefix(uvec4(size,0,0,0),total).x;
    if(lane<=49) offsets[lane]=first;
    if(lane==0) processed=0;
    barrier();
    uint n=min(total.x,1024u);
    for(uint zone=0;zone<49;zone++) {
        uint start=offsets[zone], end=min(n,offsets[zone+1]);
        for(uint i=start+lane;i<end;i+=ISPC_GROUP_SIZE) {
            uint id=uint(d[cells[zone]+i-start]), a=actor(id);
            int radius=max(d[a+3]&255,d[v+7]);
            int footprint=d[npcMasks+id*64+30]&255;
            int dx=d[v]-d[a], dz=d[v+1]-d[a+1];
            bool hit=footprint>0 && min(dx,dz)>=-min(radius,31) &&
                max(dx,dz)<=min(radius+footprint-1,31) && inRange(v,a,31);
            if(hit && (d[a+3]&256)!=0)
                hit=(uint(d[allowedBase+id*64+viewer/32])&(1u<<(viewer&31)))!=0;
            uint slot=id&511;
            while(reverseMap[slot]!=0 && (reverseMap[slot]&65535)!=id) slot=(slot+1)&511;
            uint rank=reverseMap[slot]>>16;
            candidates[i]=hit ? id|(rank<<16) : 0xffffffffu;
        }
    }
    barrier();
    uint step=(n+ISPC_GROUP_SIZE-1)/ISPC_GROUP_SIZE, lo=lane*step, hi=min(lo+step,n);
    uint matches=0;
    for(uint i=lo;i<hi;i++) matches+=uint(candidates[i]!=0xffffffffu);
    uint at=prefix(uvec4(matches,0,0,0),total).x;
    for(uint i=lo;i<hi;i++) if(candidates[i]!=0xffffffffu) compacted[at++]=candidates[i];
    barrier();
    uint used=min(total.x,149u);
    for(uint i=lane;i<used;i+=ISPC_GROUP_SIZE) chosen[i]=compacted[i];
    if(total.x>149) {
        uint limit=total.x;
        uvec4 w=uvec4(0);
        for(uint i=lo;i<min(hi,limit);i++) {
            w.x+=uint(i<149 && compacted[i]<65536);
            w.y+=uint(i>=149 && compacted[i]>=65536);
        }
        uvec4 pos=prefix(w,total);
        for(uint i=lo;i<min(hi,149u);i++) if(compacted[i]<65536) slots[pos.x++]=i;
        barrier();
        for(uint i=max(lo,149u);i<min(hi,limit);i++)
            if(compacted[i]>=65536 && pos.y<total.x) chosen[slots[pos.y++]]=compacted[i];
    }
    barrier();
    for(uint i=lane;i<used;i+=ISPC_GROUP_SIZE) {
        uint e=chosen[i], id=e&65535;
        if(e>=65536 && d[v+8]==0 && (d[actor(id)+4]&3)==0) {
            keep[(e>>16)-1]=1;
            atomicMax(processed,e>>16);
        }
    }
    barrier();
    for(uint i=lane;i<processed;i+=ISPC_GROUP_SIZE) items[i]=keep[i]!=0 ? (prior[i]|((i+1)<<16)) : 65535;
    const uint block=(149u+ISPC_GROUP_SIZE-1u)/ISPC_GROUP_SIZE;
    uint adds=0;
    for(uint i=block*lane;i<min(block*lane+block,used);i++) {
        uint e=chosen[i];
        if(e<65536 || keep[(e>>16)-1]==0) adds++;
    }
    uint dest=processed+prefix(uvec4(adds,0,0,0),total).x;
    for(uint i=block*lane;i<min(block*lane+block,used);i++) {
        uint e=chosen[i];
        if(e<65536 || keep[(e>>16)-1]==0) items[dest++]=e;
    }
    if(lane==0) itemCount=processed+total.x;
    barrier();
}
