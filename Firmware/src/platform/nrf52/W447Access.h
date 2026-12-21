#pragma once
// Included once, by the XIAO BLE implementation.
#include "W447Gate.h"
#include "PowerStatus.h"
#include <InternalFileSystem.h>

extern void airTopRoute(uint8_t *);
namespace w447 {
static Enrollment gate;
static volatile uint16_t trusted=BLE_CONN_HANDLE_INVALID;
static bool ownsUsb=false, available=false;
static uint32_t lastUsb=0;
static uint32_t connectedAt=0;
static uint8_t outcome=0;
static uint8_t reservedSlot=4;
static bool usb() { return Serial.dtr() && Serial; }
static bool priority() { return ownsUsb && usb() && uint32_t(millis()-lastUsb)<6500; }
static bool permitted(uint16_t h) {return h!=BLE_CONN_HANDLE_INVALID && h==trusted && !priority();}
static bool secure(uint16_t h) {
    ble_gap_conn_sec_t s{};
    return sd_ble_gap_conn_sec_get(h,&s)==NRF_SUCCESS && s.sec_mode.sm==1 && s.sec_mode.lv>=3 && s.encr_key_size==16;
}
static const char *names[]={"/w447p0","/w447p1","/w447p2","/w447p3"};
static bool readSlot(uint8_t i,uint8_t *addr) {
    if(i>=4)return false;
    Adafruit_LittleFS_Namespace::File f(names[i],Adafruit_LittleFS_Namespace::FILE_O_READ,InternalFS);
    if(!f)return false;
    bool ok=f.size()==6 && f.read(addr,6)==6;
    f.close();
    return ok;
}
static int slot(const uint8_t *addr) {
    uint8_t tmp[6];
    for(uint8_t i=0;i<4;i++)if(readSlot(i,tmp)&&memcmp(addr,tmp,6)==0)return i;
    return -1;
}
static int freeSlot() {
    uint8_t tmp[6];
    for(uint8_t i=0;i<4;i++)if(!readSlot(i,tmp))return i;
    return 4;
}
static bool storeSlot(const uint8_t *addr) {
    if(slot(addr)>=0)return true;
    if(reservedSlot>=4)return false;
    auto name=names[reservedSlot];
    if(InternalFS.exists(name))return false;
    Adafruit_LittleFS_Namespace::File f(name,Adafruit_LittleFS_Namespace::FILE_O_WRITE,InternalFS);
    if(!f)return false;
    bool ok=f.write(addr,6)==6;
    f.close();
    if(!ok||slot(addr)<0){InternalFS.remove(name);return false;}
    return true;
}
static void disconnectAll(){
    trusted=BLE_CONN_HANDLE_INVALID;
    if(Bluefruit.connected()) Bluefruit.disconnect(0);
}
static void cancel(){
    if(gate.pending){gate.cancel();outcome=4;disconnectAll();}
}
static bool drop(uint8_t i,const uint8_t *expected) {
    ble_gap_addr_t id{};
    if(!readSlot(i,id.addr)||memcmp(id.addr,expected,6)!=0)return false;
    cancel();disconnectAll();
    if(!InternalFS.remove(names[i]))return false;
    bond_remove_key(BLE_GAP_ROLE_PERIPH,&id);
    return true;
}
// The USB console alone can open or refresh the enrolment window. A BLE
// ToRadio packet never reaches this handler. No PIN enters persistent config.
static size_t info(uint8_t *out,bool full,uint8_t op) {
    memset(out,0,64);
    out[1]='W';out[2]='4';out[3]=op;
    out[4]=full?outcome:0;
    if(powerStatus && powerStatus->getHasBattery()){
        int mv=powerStatus->getBatteryVoltageMv();
        if(mv>0 && mv<65536){out[5]=mv;out[6]=mv>>8;}
        out[7]=powerStatus->getBatteryChargePercent();
#ifdef EXT_CHRG_DETECT
        out[8]=powerStatus->getIsCharging()?2:1;
#endif
    }
    if(full){
        Bluefruit.getAddr(out+9);
        for(unsigned i=0;i<4;i++)if(readSlot(i,out+16+6*i))out[15]|=1u<<i;
    }
    snprintf((char*)out+40,24,"R12-%s",optstr(APP_VERSION));
    airTopRoute(out+64);
    return 104;
}
}
size_t w447Usb(const uint8_t *b,size_t n,uint8_t *out) {
    using namespace w447;
    if(!available||!usb()||n<4||b[0]||b[1]!='W'||b[2]!='4')return 0;
    uint8_t op=b[3];
    if(op<1||op>6)return 0;
    uint32_t now=millis();
    if(!priority()&&op!=6)disconnectAll();
    ownsUsb=true;lastUsb=now;
    if(op==2 && n==10){
        cancel();
        reservedSlot=freeSlot();
        bool valid=b[4]!='0';
        for(size_t i=4;i<10;i++)valid&=b[i]>='0'&&b[i]<='9';
        if(reservedSlot>=4)outcome=3;
        else if(valid&&!Bluefruit.connected()){
            char pin[7]={};
            memcpy(pin,b+4,6);
            bool ok=Bluefruit.Security.setPIN(pin);
            memset(pin,0,sizeof(pin));
            if(ok){gate.arm(now);outcome=1;}else outcome=4;
        }else outcome=4;
    }else if(op==3&&n==11){
        outcome=drop(b[4],b+5)?5:4;
    }else if(op==4||op==6){
        cancel(); if(op==6){ownsUsb=false;disconnectAll();}
    }else if(op==5&&gate.pending){
        gate.keep(now,usb());
        if(!gate.pending){outcome=4;disconnectAll();}
    }
    return info(out,true,op);
}
void w447Tick(){
    using namespace w447;
    if(!available)return;
    if(gate.pending&&!gate.live(millis(),usb())){outcome=4;disconnectAll();}
    if(ownsUsb&&!priority()){ownsUsb=false;disconnectAll();}
    if(!gate.pending && trusted==BLE_CONN_HANDLE_INVALID && Bluefruit.connected() &&
        uint32_t(millis()-connectedAt)>=12000)disconnectAll();
}
// Intercept only the SoftDevice security events for the peripheral. Refuse
// new pairing before Bluefruit can accept it or write keys. The build also
// verifies this linker hook against the pinned nRF52 BSP.
extern "C" void __real__ZN11BLESecurity13_eventHandlerEP9ble_evt_t(BLESecurity*,ble_evt_t*);
extern "C" void __wrap__ZN11BLESecurity13_eventHandlerEP9ble_evt_t(BLESecurity *self,ble_evt_t *e){
    using namespace w447;
    uint16_t h=e->evt.gap_evt.conn_handle;
    auto *conn=Bluefruit.Connection(h);
    auto id=e->header.evt_id;
    if(conn && conn->getRole()==BLE_GAP_ROLE_PERIPH){
        if(id==BLE_GAP_EVT_CONNECTED){connectedAt=millis();trusted=BLE_CONN_HANDLE_INVALID;}
        auto &p=e->evt.gap_evt.params;
        if(id==BLE_GAP_EVT_SEC_PARAMS_REQUEST){
            if(!gate.start(millis(),usb(),p.sec_params_request.peer_params.bond)){
                sd_ble_gap_sec_params_reply(h,BLE_GAP_SEC_STATUS_PAIRING_NOT_SUPP,nullptr,nullptr);
                return;
            }
        }else if(id==BLE_GAP_EVT_SEC_INFO_REQUEST){
            bond_keys_t keys{};
            if(!conn->loadBondKey(&keys)||slot(keys.peer_id.id_addr_info.addr)<0){
                sd_ble_gap_sec_info_reply(h,nullptr,nullptr,nullptr);
                return;
            }
        }else if(id==BLE_GAP_EVT_AUTH_STATUS){
            auto &a=p.auth_status;
            if(!gate.finish(millis(),usb(),a.bonded,a.auth_status==BLE_GAP_SEC_STATUS_SUCCESS&&secure(h))){
                outcome=4;trusted=BLE_CONN_HANDLE_INVALID;Bluefruit.disconnect(h);return;
            }
            __real__ZN11BLESecurity13_eventHandlerEP9ble_evt_t(self,e);
            auto addr=conn->getPeerAddr();
            if(!conn->bonded()||!storeSlot(addr.addr)){outcome=4;Bluefruit.disconnect(h);return;}
            outcome=2;
            return;
        }else if(id==BLE_GAP_EVT_CONN_SEC_UPDATE){
            auto addr=conn->getPeerAddr();
            if(!gate.pending && conn->bonded() && secure(h) && slot(addr.addr)>=0 && !priority())trusted=h;
        }
    }
    __real__ZN11BLESecurity13_eventHandlerEP9ble_evt_t(self,e);
}
