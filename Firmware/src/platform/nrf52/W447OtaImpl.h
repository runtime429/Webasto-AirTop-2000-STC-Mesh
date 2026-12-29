#pragma once
#include "W447Ota.h"
#include <stddef.h>

namespace w447ota {
static BLEService maintenance("197a4470-6e9a-471d-81ab-0f50fd268a20");
static BLECharacteristic authorize("197a4471-6e9a-471d-81ab-0f50fd268a20");
static uint8_t expected[12], ticket[12];
static bool installed=false;
#ifdef HELTEC_T114
static BLECharacteristic directIn("197a4472-6e9a-471d-81ab-0f50fd268a20");
static BLECharacteristic directOut("197a4473-6e9a-471d-81ab-0f50fd268a20");
static uint8_t pendingFrame[28];
static volatile bool pendingFrameReady=false;
static volatile uint16_t directHandle=BLE_CONN_HANDLE_INVALID;
static volatile uint16_t traceHandle=BLE_CONN_HANDLE_INVALID;
static volatile uint8_t traceRequest=0;
static volatile uint32_t traceId=0;
static volatile uint16_t archiveHandle=BLE_CONN_HANDLE_INVALID;
static volatile bool archivePending=false;
static uint8_t archiveRequest[28];
static volatile uint32_t closingAt=0;
#endif
static volatile bool controlMode=false;
static volatile bool open=false;
static volatile uint32_t opened=0, requested=0;
static volatile uint16_t approved=BLE_CONN_HANDLE_INVALID;
static bool authenticated(uint16_t h) {
    ble_gap_conn_sec_t s{};
    return h!=BLE_CONN_HANDLE_INVALID && sd_ble_gap_conn_sec_get(h,&s)==NRF_SUCCESS &&
        s.sec_mode.sm==1 && s.sec_mode.lv>=3 && s.encr_key_size==16;
}
#ifdef HELTEC_T114
static void incoming(uint16_t h,BLECharacteristic *,uint8_t *data,uint16_t n){
    if(n!=40 || !directActive() || closingAt || !authenticated(h) || memcmp(expected,data,12) ||
       !directOut.notifyEnabled(h))return;
    if(!memcmp(data+12,"RG12",4)){
        if(directHandle!=h||archivePending||data[20]<1||data[20]>3)return;
        archiveHandle=h;memcpy(archiveRequest,data+12,28);__DMB();archivePending=true;
        return;
    }
    if(!memcmp(data+12,"DB11",4)){
        uint32_t id=0;memcpy(&id,data+16,4);
        uint8_t kind=data[20];
        if(!id||directHandle!=h||(kind!=1&&kind!=2&&kind!=5))return;
        if(kind!=1&&(traceHandle!=h||id!=traceId))return;
        if(traceRequest&&kind!=2)return;
        traceHandle=h;traceId=id;__DMB();traceRequest=kind;
        return;
    }
    if(pendingFrameReady)return;
    directHandle=h;
    memcpy(pendingFrame,data+12,28);
    __DMB();pendingFrameReady=true;
}
#endif
static void control(uint16_t h,BLECharacteristic *,uint8_t *value,uint16_t n) {
    if(n!=16 || !authenticated(h) || memcmp(value,"W8!",3))return;
#ifdef HELTEC_T114
    if(controlMode || value[3]!='T' || !otaAlive() || memcmp(value+4,expected,12))return;
#else
    if(value[3]!='X' || !w447::permitted(h) || w447::gate.pending ||
        memcmp(value+4,"XIAO-R8-DFU!",12))return;
#endif
    requested=millis();
    approved=h;
}
// Bootloader 2.6.3 reads the Nordic bond handoff once from NOINIT.
struct Handoff {
    ble_gap_addr_t address;
    ble_gap_irk_t irk;
    ble_gap_enc_key_t key;
    uint8_t attrs[8];
    uint16_t crc;
};
static_assert(offsetof(Handoff,crc)==60,"nRF52 handoff ABI");
static uint16_t crc16(const uint8_t *bytes,size_t n) {
    uint16_t v=0xffff;
    while(n--){
        v^=uint16_t(*bytes++)<<8;
        for(int i=0;i<8;i++) v=(v<<1)^((v&0x8000)?0x1021:0);
    }
    return v;
}
}
using namespace w447ota;
static void otaSetup() {
    maintenance.setPermission(SECMODE_ENC_WITH_MITM,SECMODE_ENC_WITH_MITM);
    if(maintenance.begin()!=NRF_SUCCESS)return;
    authorize.setProperties(CHR_PROPS_WRITE);
    authorize.setPermission(SECMODE_NO_ACCESS,SECMODE_ENC_WITH_MITM);
    authorize.setFixedLen(16);
    authorize.setWriteCallback(control);
    if(authorize.begin()!=NRF_SUCCESS)return;
#ifdef HELTEC_T114
    directIn.setProperties(CHR_PROPS_WRITE);
    directIn.setPermission(SECMODE_NO_ACCESS,SECMODE_ENC_WITH_MITM);
    directIn.setFixedLen(40);directIn.setWriteCallback(incoming);
    if(directIn.begin()!=NRF_SUCCESS)return;
    directOut.setProperties(CHR_PROPS_NOTIFY);
    directOut.setPermission(SECMODE_ENC_WITH_MITM,SECMODE_NO_ACCESS);
    directOut.setMaxLen(96);
    if(directOut.begin()!=NRF_SUCCESS)return;
#endif
    installed=true;
}
bool otaAlive() { return w447ota::open && uint32_t(millis()-opened)<(controlMode?21600000UL:300000UL); }
bool otaReady() {
    return approved!=BLE_CONN_HANDLE_INVALID && uint32_t(millis()-requested)>=400 &&
           uint32_t(millis()-requested)<4000;
}
void otaClose() {
    w447ota::open=false;approved=BLE_CONN_HANDLE_INVALID;
    memset(expected,0,sizeof(expected));memset(ticket,0,sizeof(ticket));
#ifdef HELTEC_T114
    controlMode=false;pendingFrameReady=false;closingAt=0;directHandle=BLE_CONN_HANDLE_INVALID;
    traceHandle=BLE_CONN_HANDLE_INVALID;traceRequest=0;traceId=0;
    archiveHandle=BLE_CONN_HANDLE_INVALID;archivePending=false;
    memset(pendingFrame,0,sizeof(pendingFrame));
    if(!installed)return;
    Bluefruit.Advertising.restartOnDisconnect(false);
    Bluefruit.Advertising.stop();
    if(Bluefruit.connected())Bluefruit.disconnect(0);
    Bluefruit.setTxPower(-40);
#endif
}
bool otaTicket(uint8_t *dest) {
    if(!otaAlive())return false;
    memcpy(dest,ticket,12);return true;
}
bool otaOpen(const uint8_t *nonce,bool direct) {
#ifdef HELTEC_T114
    uint32_t entropy;
    if(w447ota::open || !installed || config.bluetooth.enabled || Bluefruit.connected() ||
       !HardwareRNG::fill((uint8_t*)&entropy,sizeof(entropy)))return false;
    char pass[7];snprintf(pass,sizeof(pass),"%06lu",100000UL+(entropy%900000UL));
    if(!Bluefruit.Security.setPIN(pass))return false;
    memcpy(expected,nonce,12);
    memcpy(ticket,pass,6);
    Bluefruit.getAddr(ticket+6);
    Bluefruit.Advertising.clearData();
    Bluefruit.ScanResponse.clearData();
    Bluefruit.Advertising.addFlags(BLE_GAP_ADV_FLAGS_LE_ONLY_GENERAL_DISC_MODE);
    Bluefruit.Advertising.addService(maintenance);
    Bluefruit.ScanResponse.addName();
    Bluefruit.setTxPower(0);
    Bluefruit.Advertising.setInterval(80,320);
    Bluefruit.Advertising.setFastTimeout(30);
    Bluefruit.Advertising.restartOnDisconnect(true);
    approved=BLE_CONN_HANDLE_INVALID;
    controlMode=direct;opened=millis();w447ota::open=true;
    if(Bluefruit.Advertising.start(direct?0:300))return true;
    otaClose();
#endif
    return false;
}
#ifdef HELTEC_T114
bool directActive(){return controlMode && otaAlive();}
void debugDisconnect(uint16_t h){
    if(archiveHandle==h){archiveHandle=BLE_CONN_HANDLE_INVALID;archivePending=false;}
    if(directHandle==h){directHandle=BLE_CONN_HANDLE_INVALID;pendingFrameReady=false;}
    if(traceHandle==h){traceHandle=BLE_CONN_HANDLE_INVALID;traceRequest=0;traceId=0;}
}
bool ringConnected(){
    auto h=archiveHandle;
    return h!=BLE_CONN_HANDLE_INVALID&&h==directHandle&&directActive()&&!closingAt&&authenticated(h)&&directOut.notifyEnabled(h);
}
bool ringTake(uint8_t *request){
    if(!archivePending||!ringConnected())return false;
    __DMB();memcpy(request,archiveRequest,28);archivePending=false;return true;
}
bool ringSend(const uint8_t *bytes,uint16_t length){
    if(!ringConnected()||length>96)return false;
    ble_gatts_hvx_params_t hvx{};
    hvx.handle=directOut.handles().value_handle;hvx.type=BLE_GATT_HVX_NOTIFICATION;
    hvx.p_len=&length;hvx.p_data=const_cast<uint8_t*>(bytes);
    return sd_ble_gatts_hvx(archiveHandle,&hvx)==NRF_SUCCESS;
}
bool directConnected(){
    const uint16_t h=directHandle;
    return h!=BLE_CONN_HANDLE_INVALID&&directActive()&&!closingAt&&authenticated(h)&&directOut.notifyEnabled(h);
}
bool debugConnected(){
    const uint16_t h=traceHandle;
    return h!=BLE_CONN_HANDLE_INVALID&&h==directHandle&&directActive()&&!closingAt&&
           authenticated(h)&&directOut.notifyEnabled(h);
}
bool debugTake(uint8_t *command,uint32_t *id){
    if(!traceRequest||!debugConnected())return false;
    __DMB();*command=traceRequest;*id=traceId;traceRequest=0;return true;
}
bool debugSend(const uint8_t *data,uint16_t length){
    // Nonblocking. A full BLE queue must never stall W-Bus processing.
    uint32_t id;memcpy(&id,data+4,4);
    if(!debugConnected()||id!=traceId||length>81)return false;
    ble_gatts_hvx_params_t hvx{};
    hvx.handle=directOut.handles().value_handle;hvx.type=BLE_GATT_HVX_NOTIFICATION;
    hvx.p_len=&length;hvx.p_data=const_cast<uint8_t*>(data);
    return sd_ble_gatts_hvx(traceHandle,&hvx)==NRF_SUCCESS;
}
bool directTake(uint8_t *frame){
    if(!directActive()||!pendingFrameReady||closingAt)return false;
    __DMB();memcpy(frame,pendingFrame,28);pendingFrameReady=false;
    return authenticated(directHandle);
}
void directReply(const uint8_t *data,unsigned len){
    if(directActive()&&authenticated(directHandle)&&len<=96)
        directOut.notify(directHandle,data,len);
}
void directEnd(){if(directActive())closingAt=millis()|1u;}
void directTick(){
    if(controlMode && (!otaAlive() || (closingAt && int32_t(millis()-closingAt)>=500)))otaClose();
}
#endif
void otaPoll() {
    if(!otaReady())return;
    uint16_t h=approved;
    approved=BLE_CONN_HANDLE_INVALID;
#ifdef HELTEC_T114
    if(!otaAlive())return;
#else
    if(!w447::permitted(h) || w447::gate.pending)return;
#endif
    BLEConnection *conn=Bluefruit.Connection(h);
    bond_keys_t keys{};
    if(!conn || !authenticated(h) || !conn->loadBondKey(&keys))return;
    Handoff peer{};
    peer.address=keys.peer_id.id_addr_info;
    peer.irk=keys.peer_id.id_info;
    peer.key=keys.own_enc;
    uint8_t exists=0;for(auto b:peer.irk.irk)exists|=b;
    if(!exists)return;
    uint16_t n=sizeof(peer.attrs);
    sd_ble_gatts_sys_attr_get(h,peer.attrs,&n,BLE_GATTS_SYS_ATTR_FLAG_SYS_SRVCS);
    peer.crc=w447ota::crc16((uint8_t*)&peer,offsetof(Handoff,crc));
    Bluefruit.Advertising.restartOnDisconnect(false);
#ifdef HELTEC_T114
    // Invalidate the app handles before the bonded peer sees a different GATT database.
    // S140 6.1.1 rejects an end handle above the last allocated attribute.
    uint32_t changed=sd_ble_gatts_service_changed(h,1,directOut.handles().value_handle);
    if(changed==NRF_SUCCESS)delay(100);
    LOG_INFO("W447 GATT switch size=%u changed=%lu",n,changed);
#endif
    conn->disconnect();
    delay(100);
    if(sd_power_gpregret_clr(0,0xff)!=NRF_SUCCESS || sd_power_gpregret_set(0,0xb1)!=NRF_SUCCESS)return;
    sd_softdevice_disable();
    __disable_irq();
    memcpy((void*)0x20007f80UL,&peer,sizeof(peer));
    __DSB();
    NVIC_SystemReset();
}
