#pragma once
#include <InternalFileSystem.h>

// Included once from WebastoModule.cpp. The only write path is SerialConsole.
namespace webasto {
static uint32_t selfId=0, peer=0;
static uint8_t peerKey[32]={};
static bool paired=false, pairLoaded=false;
#ifdef HELTEC_T114
constexpr uint8_t boardRole=2;
#else
constexpr uint8_t boardRole=1;
#endif
struct Identity { uint32_t id; uint8_t key[32]; };
struct Binding { Identity own, other; };
static_assert(sizeof(Binding)==72,"pair format");
static const char pairPath[]="/atpair9";
static bool validIdentity(const Identity &v){
    uint8_t any=0;
    for(uint8_t c:v.key)any|=c;
    return v.id!=0 && v.id!=UINT32_MAX && any;
}
static bool ownIdentity(Identity &v) {
    if(!nodeDB || config.security.public_key.size!=32 || config.security.private_key.size!=32)return false;
    v.id=nodeDB->getNodeNum();
    memcpy(v.key,config.security.public_key.bytes,32);
    return validIdentity(v);
}
static bool validPair(const Binding &v,const Identity &own){
    return !memcmp(&v.own,&own,sizeof(own)) && validIdentity(v.other) &&
           v.other.id!=own.id && memcmp(v.other.key,own.key,32);
}
static bool readBinding(Binding &v){
    Adafruit_LittleFS_Namespace::File f(pairPath,Adafruit_LittleFS_Namespace::FILE_O_READ,InternalFS);
    if(!f)return false;
    Binding second{};
    bool ok=f.size()==2*sizeof(v) && f.read((uint8_t*)&v,sizeof(v))==sizeof(v)
        && f.read((uint8_t*)&second,sizeof(second))==sizeof(second) && !memcmp(&v,&second,sizeof(v));
    f.close();return ok;
}
static bool storeBinding(const Binding &v){
    if(InternalFS.exists(pairPath))return false;
    Adafruit_LittleFS_Namespace::File f(pairPath,Adafruit_LittleFS_Namespace::FILE_O_WRITE,InternalFS);
    if(!f)return false;
    bool ok=f.write((const uint8_t*)&v,sizeof(v))==sizeof(v) &&
        f.write((const uint8_t*)&v,sizeof(v))==sizeof(v);
    f.close();
    Binding check{};
    if(ok && readBinding(check) && !memcmp(&v,&check,sizeof(v)))return true;
    InternalFS.remove(pairPath);return false;
}
static void activate(const Binding &v){
    selfId=v.own.id;peer=v.other.id;
    memcpy(peerKey,v.other.key,32);
    paired=true;
}
static bool profileOK(){
    return !moduleConfig.serial.enabled &&
        config.position.gps_mode==meshtastic_Config_PositionConfig_GpsMode_NOT_PRESENT &&
        config.bluetooth.enabled==(boardRole==1);
}
static void loadPair(){
    Identity id{};
    if(pairLoaded || !ownIdentity(id))return;
    Binding v{};
    if(readBinding(v) && validPair(v,id))activate(v);
    pairLoaded=true;
}
}
// Trusted phone status extension. The USB provisioning command is separate.
void airTopRoute(uint8_t *out){
    using namespace webasto;
    memset(out,0,40);
    if(!paired || !profileOK())return;
    memcpy(out,&selfId,4);memcpy(out+4,&peer,4);memcpy(out+8,peerKey,32);
}
size_t airTopUsb(const uint8_t *b,size_t n,uint8_t *out){
    using namespace webasto;
    if(!Serial.dtr() || !Serial || n<4 || memcmp(b,"\0W4",3) ||
       !((b[3]==7 && n==4)||(b[3]==8 && n==80)))return 0;
    memset(out,0,80);
    memcpy(out,b,4);out[4]=boardRole;out[5]=9;out[6]=2;
    Identity own{};
    if(!ownIdentity(own))return 80;
    loadPair();
    memcpy(out+8,&own,36);
    if(!profileOK()){out[6]=3;return 80;}
    if(b[3]==8){
        Binding request{};
        memcpy(&request,b+8,72);
        if(b[4]!=boardRole || b[5]!=9 || b[6] || b[7] || !validPair(request,own))return 80;
        if(!paired){
            if(!storeBinding(request))return 80;
            activate(request);
        }
    }
    if(paired){
        Binding stored{};
        if(!readBinding(stored)||!validPair(stored,own)||stored.other.id!=peer ||
           memcmp(stored.other.key,peerKey,32))return 80;
        memcpy(out+44,&stored.other,36);out[6]=1;
    }else if(!InternalFS.exists(pairPath))out[6]=0;
    return 80;
}
