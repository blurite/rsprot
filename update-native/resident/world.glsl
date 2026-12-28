// An actor is addressed by its protocol index. A zone contains its key,
// counts, dirty bit, ordered survivors and up to 256 new arrivals.
const uint playerMasks=2048*24;
const uint npcBase=2048*12, npcMasks=npcBase+65536*12;
// Mask addresses occupy 24 bits. Keep the large GPU-only zone table last.
const uint persistentBase=npcMasks+65536*64;
const uint allowedBase=persistentBase+65536*28;
const uint zoneBase=allowedBase+65536*64, zoneSlots=32768, zoneStride=516;
uint key(int x,int z,int level) {
    return 1u+((uint(level)<<22)|(uint(x)<<11)|uint(z));
}
uint cell(uint k,uint probe) {
    return zoneBase+((((k*2654435769u)>>17)+probe)&(zoneSlots-1))*zoneStride;
}
const uint instanceBase=2048*(24+448);
// The player pass reads positions and visibility for every viewer/target pair.
const uint visibilityBase=instanceBase+2048*65;
