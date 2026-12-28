// Shared by the Vulkan change pass and native SIMD scene. The caller
// supplies the input records, persistent actor arrays and (GPU only) zone table.
uint pos, acc, dest;
void byteField(uint value) {
#ifdef __cplusplus
    if(pos>=maskLimit) throw std::invalid_argument("Oversized actor mask");
#endif
    acc|=(value&255u)<<((pos&3)*8);
    if((++pos&3)==0) { d[dest+pos/4-1]=int(acc); acc=0; }
}
uint extraBase() { return 2+words[0]*16+(words[1]&65535u)*12; }
#ifdef __cplusplus
int variant(uint start, uint& source, uint limit) {
#else
int variant(uint start, inout uint source, uint limit) {
#endif
    uint length=min(words[source++],limit);
    uint n=(length+3)/4;
    for(uint i=0;i<n;i++) d[start+i]=int(words[source+i]);
    source+=n;
    return length==0 ? 0 : int(start|(length<<24));
}
void textField(uint text) {
    if(text<65536) {
        byteField(text);
        if(text>255) byteField(text>>8);
    } else {
        uint begin=extraBase()+(text&0xffffff);
        for(uint j=0;j<(text>>24);j++) byteField(words[begin+j/4]>>(8*(j&3)));
    }
    byteField(0);
}
void hitField(uint hit, bool self, uint count) {
    byteField(count);
    byteField(hit>>(self ? 8 : 16));
    byteField(hit>>24);
    byteField(0); byteField(4);
}
// Masks use desktop flag order, transformed bytes and little-byte-first
// descriptor storage. Kotlin validates each compact field before dispatch.
int encode(uint start, uint flags, uint seq, uint text, uint hit, uint body, bool self, bool added) {
    if((flags&255)==0) return 0;
    dest=start; acc=0; pos=0;
    bool face=(flags&8)!=0;
    bool say=(flags&64)!=0 && !added, sequence=(flags&32)!=0, damage=(flags&128)!=0;
#ifdef PLAYER
    bool appearance=(flags&16)!=0;
    bool speed=(flags&1)!=0, temp=(flags&2)!=0;
    bool wide=damage || speed || temp;
    byteField(uint(appearance)|(face ? 128 : 0)|(say ? 8 : 0)|(sequence ? 32 : 0)|(wide ? 2 : 0));
    if(wide) byteField((damage ? 4 : 0)|(speed ? 64 : 0)|(temp ? 16 : 0));
    if(damage) byteField(1);
    if(appearance) {
        // The revision's appearance codec supplies an opaque variable-length
        // body including the length byte. Cache this independently of hits.
        for(uint j=0;j<uint(d[body]);j++) byteField(uint(d[body+1+j/4])>>(8*(j&3)));
    }
    if(say) textField(text);
    if(speed) byteField(128-(flags>>8));
    if(damage) hitField(hit,self,127);
    if(temp) byteField(128+(flags>>16));
    if(face) {
        for(uint j=0;j<uint(d[body+42]);j++) byteField(uint(d[body+43+j/4])>>(8*(j&3)));
    }
    if(sequence) { byteField(seq>>8); byteField(seq); byteField(0u-(seq>>16)); }
#else
    byteField((face ? 8 : 0)|(say ? 128 : 0)|(sequence ? 2 : 0)|(damage ? 4 : 0));
    if(damage) { byteField(32); byteField(1); }
    if(say) textField(text);
    if(face) {
        for(uint j=0;j<words[body];j++) byteField(words[body+1+j/4]>>(8*(j&3)));
    }
    if(sequence) { byteField(seq+128); byteField(seq>>8); byteField(seq>>16); }
    if(damage) hitField(hit,self,1);
#endif
    if((pos&3)!=0) d[dest+pos/4]=int(acc);
    return int((pos<<24)|start);
}

#ifdef PLAYER
int walk(int x, int z) { return 3*(z+1)+x+1-int(z>0 || (z==0 && x>0)); }
int run(int x, int z) {
    if(abs(z)==2) return (z<0 ? 0 : 11)+x+2;
    return 7+z*2+int(x>0);
}
void movePlayer(uint a, int x, int z, int level) {
    int dx=x-d[a], dz=z-d[a+1], dl=(level-d[a+2])&3;
    int range=max(abs(dx),abs(dz));
    if(dl==0 && range<=1) {
        if(range!=0) { d[a+10]=5; d[a+11]=8|walk(dx,dz); }
    } else if(dl==0 && range==2) {
        d[a+10]=6; d[a+11]=32|run(dx,dz);
    } else if(range<16) {
        d[a+10]=15; d[a+11]=(6<<12)|(dl<<10)|((dx&31)<<5)|(dz&31);
    } else {
        d[a+10]=33; d[a+12]=1;
        d[a+11]=(3<<30)|(dl<<28)|((dx&16383)<<14)|(dz&16383);
    }
    int cx=(x>>13)-(d[a]>>13), cz=(z>>13)-(d[a+1]>>13);
    if(cx==0 && cz==0) {
        if(dl!=0) { d[a+13]=4; d[a+14]=4|dl; }
    } else if(max(abs(cx),abs(cz))<=1) {
        d[a+13]=7; d[a+14]=64|(dl<<3)|walk(cx,cz);
    } else {
        d[a+13]=20; d[a+14]=(3<<18)|(dl<<16)|((cx&255)<<8)|(cz&255);
    }
}
#endif

void applyActor(uint e) {
    uint id=words[e], flags=words[e+1], c=words[e+2], misc=words[e+3];
    uint seq=words[e+4], text=words[e+5], hit=words[e+6];
    int x=int(c&16383), z=int((c>>14)&16383), level=int(c>>28);
#ifdef PLAYER
    uint a=id*24, v=id*12, old=words[e+7];
    if(d[a+23]==0) {
        d[a]=int(old&16383); d[a+1]=int((old>>14)&16383); d[a+2]=int(old>>28);
    }
    for(uint j=10;j<=14;j++) d[a+j]=0;
    movePlayer(a,x,z,level);
    d[a]=x; d[a+1]=z; d[a+2]=level;
    d[a+3]=int(words[e+8]<<16)>>16; d[a+4]=int(words[e+8])>>16;
    d[a+5]=int(words[e+9]<<16)>>16; d[a+6]=int(words[e+9])>>16;
    d[a+7]=int(words[e+10]); d[a+8]=int(words[e+11]);
    d[a+9]=int(misc&255); d[a+23]=1+int((misc>>8)&2047);
    if((words[e+15]&0x80000000u)!=0) {
        d[a+9]|=4;
        uint src=extraBase()+(words[e+15]&0x7fffffffu);
        for(uint j=0;j<65;j++) d[instanceBase+id*65+j]=int(words[src+j]);
    }
    for(uint j=0;j<7;j++) view[v+j]=d[a+j];
    view[v+7]=int(words[e+15]>>1); view[v+8]=int(words[e+15]&1); view[v+11]=149;
    uint base=playerMasks+id*448, body=base+384;
    d[a+15]=int(words[e+12]); d[a+16]=int(flags&16);
    if(words[e+14]!=0) {
        d[body]=int(words[e+14]);
        for(uint j=0;j<(words[e+14]+3)/4;j++) d[body+1+j]=int(words[words[e+13]+j]);
    }
    uint faceLength=flags>>26;
    if(faceLength!=0) {
        d[body+42]=int(faceLength);
        uint n=(faceLength+3)/4;
        for(uint j=0;j<n;j++) d[body+43+j]=int(words[words[e+13]-n+j]);
    }
    if((misc&0x80000000u)!=0) {
        uint src=extraBase()+seq;
        for(uint j=0;j<6;j++) d[a+17+j]=variant(base+j*64,src,255);
        return;
    }
    // Current, new, previously observed and stale appearance variants.
    // A cached default speed must only be repeated for a returning viewer.
    uint added=flags|(((flags&4)!=0 && (flags&0xff00)!=0) ? 1 : 0);
    if((flags&(1u<<25))!=0) added|=8;
    uint returning=added|uint((flags&4)!=0);
    if((flags&(1u<<24))!=0) returning|=8;
    uint stale=added|(d[a+15]!=0 ? 16 : 0);
    uint both=returning|(stale&16);
    d[a+17]=encode(base,flags&~4u,seq,text,hit,body,false,false);
    d[a+18]=(flags&64)==0 && added==flags ? d[a+17] :
        encode(base+64,added&~4u,seq,text,hit,body,false,true);
    d[a+19]=returning==added ? d[a+18] : encode(base+128,returning&~4u,seq,text,hit,body,false,true);
    d[a+20]=stale==added ? d[a+18] : encode(base+192,stale&~4u,seq,text,hit,body,false,true);
    d[a+21]=(flags&128)==0 ? d[a+17] : encode(base+256,flags&~4u,seq,text,hit,body,true,false);
    d[a+22]=both==stale ? d[a+20] : encode(base+320,both&~4u,seq,text,hit,body,false,true);
#else
    uint a=npcBase+id*12;
    int reentry=0;
#ifndef __cplusplus
    uint k=key(x>>3,z>>3,level), old=uint(d[a+10]);
    if(old==0 || k!=uint(d[old])) {
        if(old!=0) atomicOr(d[old+3],1);
        enterZone(k,id,a);
    } else if(d[a+11]!=int(words[e+9]) ||
              (uint(d[npcMasks+id*64+30])>>8)!=(words[e+11]>>8)) {
        // Same cell, new arrival position. Discard the previous slot in zones.comp.
        reentry=4;
        enterZone(k,id,a);
    }
#endif
    d[a+11]=int(words[e+9]);
    d[a]=x; d[a+1]=z; d[a+2]=level; d[a+3]=int(words[e+7]&255);
    uint allowed=words[e+7]>>8;
    if(allowed!=0) {
        d[a+3]|=256;
        for(uint j=0;j<64;j++) d[allowedBase+id*64+j]=int(words[extraBase()+allowed-1+j]);
    }
    uint movement=words[e+8];
    // Teleport, new generation, and same-cell re-entry are independent.
    d[a+4]=int((movement&24)!=0)|int((movement>>29)&2)|reentry;
    uint meta=npcMasks+id*64+28;
    d[meta]=int(misc); d[meta+1]=int(words[e+10]); d[meta+2]=int(words[e+11]);
    d[a+5]=int((movement&8)==0);
    uint start=npcMasks+id*64, face=extraBase()+(flags>>8);
    int mask, added;
    if((flags&2)!=0) {
        mask=variant(start,face,112);
        added=variant(start+32,face,112);
        d[meta+3]=variant(persistentBase+id*28,face,112);
    } else {
        bool persistent=(flags&1)!=0;
        flags&=254;
        mask=encode(start,flags,seq,text,hit,face,false,false);
        added=persistent && (flags&8)==0 ? encode(start+32,flags|8,seq,text,hit,face,false,false) : mask;
        d[meta+3]=persistent ? encode(start+60,8,0,0,0,face,false,true) : 0;
    }
    d[a+6]=(movement&4)!=0 ? 11 : (movement&2)!=0 ? 7 : (movement&1)!=0 ? 8 : (mask==0 ? 1 : 3);
    d[a+7]=int((movement>>8)&63);
    d[a+8]=mask; d[a+9]=added;
#endif
}
