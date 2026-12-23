#include <InternalFileSystem.h>
struct Node {uint32_t id;uint32_t getNodeNum(){return id;}} node,*nodeDB;
struct Key {uint8_t bytes[32]; size_t size;};
struct Config {
    struct {Key public_key,private_key;} security;
    struct {int gps_mode;} position;
    struct {bool enabled;} bluetooth;
} config;
struct Modules {struct {bool enabled;} serial;} moduleConfig;
constexpr int meshtastic_Config_PositionConfig_GpsMode_NOT_PRESENT=1;
struct USB {bool active;bool dtr(){return active;}operator bool()const{return active;}} Serial;
#include "AirTopPair.h"
#include "RecordingSetting.h"
using namespace webasto;
#define CHECK(b) if(!(b))return __LINE__
static void reset(){
    paired=pairLoaded=false;peer=selfId=0;memset(peerKey,0,32);loadPair();
}
extern "C" int tests(){
    RecordingSetting flag;
    CHECK(!flag.enabled(19)&&!flag.enable(0)&&flag.enable(19));
    RecordingSetting reboot;
    CHECK(reboot.enabled(19)&&!reboot.enabled(20)&&reboot.enable(19));
    InternalFS.bytes[5]^=1;CHECK(!reboot.enabled(19));
    CHECK(reboot.enable(19)&&flag.enabled(19));
    CHECK(flag.disable()&&!reboot.enabled(19)&&flag.disable());
    nodeDB=&node;node.id=12;
    config.security.private_key.size=config.security.public_key.size=32;
    config.security.public_key.bytes[0]=6;
    config.position.gps_mode=1;config.bluetooth.enabled=boardRole==1;
    uint8_t cmd[80]={0,87,52,7},out[80],route[40];
    CHECK(!airTopUsb(cmd,4,out));Serial.active=true;
    CHECK(airTopUsb(cmd,4,out)==80&&out[4]==boardRole&&!out[6]&&!paired);
    memcpy(cmd,out,80);cmd[3]=8;cmd[44]=19;cmd[48]=10;
    CHECK(!airTopUsb(cmd,79,out));
    cmd[4]=3-boardRole;CHECK(airTopUsb(cmd,80,out)==80&&out[6]==2&&!paired);cmd[4]=boardRole;
    cmd[8]++;CHECK(airTopUsb(cmd,80,out)==80&&out[6]==2&&!paired);cmd[8]--;
    cmd[44]=12;CHECK(airTopUsb(cmd,80,out)==80&&out[6]==2&&!paired);cmd[44]=19;
    cmd[48]=6;CHECK(airTopUsb(cmd,80,out)==80&&out[6]==2&&!paired);cmd[48]=10;
    moduleConfig.serial.enabled=true;CHECK(airTopUsb(cmd,80,out)==80&&out[6]==3&&!paired);
    moduleConfig.serial.enabled=false;
    CHECK(airTopUsb(cmd,80,out)==80&&out[6]==1&&paired&&peer==19);
    reset();CHECK(paired&&peer==19&&selfId==12&&peerKey[0]==10);
    airTopRoute(route);CHECK(route[0]==12&&route[4]==19&&route[8]==10);
    cmd[44]=27;CHECK(airTopUsb(cmd,80,out)==80&&out[44]==19&&peer==19);
    node.id++;reset();CHECK(!paired);node.id--;reset();CHECK(paired);
    config.security.public_key.bytes[0]++;reset();CHECK(!paired);
    config.security.public_key.bytes[0]--;reset();CHECK(paired);
    InternalFS.bytes[119]^=1;reset();CHECK(!paired);
    CHECK(airTopUsb(cmd,80,out)==80&&out[6]==2&&!paired);
    InternalFS.used=30;reset();CHECK(!paired);
    airTopRoute(route);CHECK(!route[0]&&!route[4]&&!route[8]);
    return 0;
}
