"""Run production timer, ticket and command routing functions on a Cortex M4 with a fake clock."""
from pathlib import Path
import subprocess as sp
from tempfile import TemporaryDirectory
from elftools.elf.elffile import ELFFile
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_MODE_MCLASS
from unicorn.arm_const import UC_ARM_REG_LR, UC_ARM_REG_SP, UC_ARM_REG_R0, UC_ARM_REG_PC

src=Path(__file__).resolve().parents[1]/'Firmware/src/platform/nrf52'
impl=(src/'W447OtaImpl.h').read_text(encoding="utf-8")
# The platform-dependent bootloader handoff and radio setup stay outside this unit test.
body=impl[impl.index('namespace w447ota'):impl.index('// Bootloader 2.6.3')]
body+='\n}\nusing namespace w447ota;\n'
body+=impl[impl.index('bool otaAlive()'):impl.index('bool otaOpen(')]
body+=impl[impl.index('#ifdef HELTEC_T114\nbool directActive()'):impl.index('void otaPoll()')]
stub=r'''
#include <stdint.h>
#include <string.h>
#include "W447Ota.h"
#include "../../modules/WBusDebug.h"
#include "../../modules/WBusRing.h"
#define BLE_CONN_HANDLE_INVALID 65535
#define NRF_SUCCESS 0
#define __DMB() __asm__ volatile ("dmb")
static uint32_t clockMs;
static bool tracing=false;
void traceBluetooth(bool enabled){tracing=enabled;}
uint32_t millis(){return clockMs;}
static uint8_t level=3;
struct ble_gap_conn_sec_t {struct {uint8_t sm,lv;} sec_mode;uint8_t encr_key_size;};
int sd_ble_gap_conn_sec_get(uint16_t h,ble_gap_conn_sec_t* out){
    *out={{1,level},16};return h==0?0:1;
}
struct BLEService { constexpr BLEService(const char*){} };
struct ble_gatts_hvx_params_t {uint16_t handle;uint8_t type;uint16_t *p_len;uint8_t *p_data;};
#define BLE_GATT_HVX_NOTIFICATION 1
struct MockHandles{uint16_t value_handle;};
static unsigned packets=0;
int sd_ble_gatts_hvx(uint16_t h,ble_gatts_hvx_params_t *p){++packets;return h==0?0:1;}
struct BLECharacteristic {
    MockHandles handles(){return {7};}
    constexpr BLECharacteristic(const char*){}
    bool notifyEnabled(uint16_t){return true;}
    void notify(uint16_t,const uint8_t*,unsigned){}
};
struct Radio {
    struct {bool stopped;void restartOnDisconnect(bool){} void stop(){stopped=true;}} Advertising;
    bool closed;
    bool connected(){return true;}
    void disconnect(int){closed=true;}
    void setTxPower(int){}
} Bluefruit;
'''
module=(src/'../../modules/WebastoModule.cpp').read_text(encoding='utf-8')
recording=module[module.index('    bool restoreChecked='):module.index('    uint32_t resetAt=')]
tests=r'''
#define CHECK(x) if(!(x))return __LINE__

alignas(8) static uint8_t flash[32][4096];
static unsigned savedPeer=0;
struct Store {
    bool enable(uint32_t p){savedPeer=p;return true;}
    bool enabled(uint32_t p){return savedPeer==p;}
    bool disable(){savedPeer=0;return true;}
    int ready=0;
    bool available(){return true;}
    const void *read(unsigned slot)const{return flash[slot];}
    bool submit(unsigned slot,const void *page){
        if(slot>=32||ready)return false;
        memcpy(flash[slot],page,4096);ready=1;return true;
    }
    int result(){int r=ready;ready=0;return r;}
};
using Ring=webasto::WBusRing<Store>;
using webasto::WBusDebug;
using webasto::WBusRing;
using T114Storage=Store;
struct HardwareRNG { static bool fill(uint8_t *p,unsigned n){memset(p,21,n);return true;} };
struct Receiver {
    uint32_t peer=77;
    WBusDebug capture;
    Ring archive;
    // PRODUCTION_RECORDING
};
extern "C" { uint8_t example[1024]; }
static unsigned pos;
bool stream(const uint8_t *p,unsigned n){
    if(n>96||pos+n+1>sizeof example)return false;
    example[pos++]=n;memcpy(example+pos,p,n);pos+=n;return true;
}
extern "C" int tests(){
    uint8_t frame[28],packet[40]={},ota[16]={'W','8','!','T'};
    clockMs=0xffff0000u;
    w447ota::open=controlMode=installed=true;
    opened=clockMs;expected[0]=ota[4]=42;packet[12]=87;
    CHECK(directActive());
    incoming(0,nullptr,packet,40);CHECK(!directTake(frame));
    packet[0]=42;level=2;incoming(0,nullptr,packet,40);CHECK(!directTake(frame));
    level=3;incoming(0,nullptr,packet,39);CHECK(!directTake(frame));
    incoming(0,nullptr,packet,40);CHECK(directTake(frame)&&frame[0]==87&&!directTake(frame)&&directConnected());
    control(0,nullptr,ota,16);CHECK(approved==BLE_CONN_HANDLE_INVALID);
    uint8_t cmd;uint32_t id;
    webasto::WBusDebug capture;
    using Tap=webasto::WBusDebug;
    CHECK(!capture.enabled&&!debugConnected());
    memcpy(packet+12,"DB11",4);packet[16]=21;packet[20]=1;
    packet[0]=0;incoming(0,nullptr,packet,40);CHECK(!debugTake(&cmd,&id));
    packet[0]=42;incoming(0,nullptr,packet,40);
    CHECK(debugConnected()&&debugTake(&cmd,&id)&&cmd==1&&id==21&&!directTake(frame));
    capture.control(cmd,id,clockMs);CHECK(capture.enabled&&capture.count==1);
    capture.drain(debugSend);CHECK(!capture.count&&packets==1);
    capture.receive(0,clockMs);capture.receive(255,clockMs+5);
    capture.transmit(packet,7,clockMs+10);
    CHECK(capture.count==2&&capture.queue[1].bytes[8]==Tap::Rx&&capture.queue[2].bytes[8]==Tap::Tx);
    CHECK(capture.queue[1].length==19&&capture.queue[1].bytes[17]==0&&capture.queue[1].bytes[18]==255);
    capture.drain([](const uint8_t*,unsigned){return false;});CHECK(capture.count==2);
    capture.receive(0x24,clockMs+11);capture.tick(true,clockMs+42);CHECK(capture.count==3);
    for(int n=0;n<40;n++)capture.transmit(packet,7,clockMs+80);
    CHECK(capture.count==Tap::slots&&capture.queue[capture.head].bytes[9]>1);
    packet[20]=2;incoming(0,nullptr,packet,40);CHECK(debugTake(&cmd,&id));
    capture.control(cmd,id,clockMs+100);CHECK(!capture.enabled);
    while(capture.count)capture.drain(debugSend);
    CHECK(!capture.session);
    capture.control(1,21,0xfffffff0u);capture.tick(true,100);CHECK(capture.enabled);
    capture.control(5,21,15000);capture.tick(true,16000);CHECK(capture.enabled);
    capture.tick(true,31000);CHECK(!capture.session&&!capture.enabled);
    capture.control(1,21,clockMs);debugDisconnect(0);
    capture.tick(debugConnected(),clockMs);
    CHECK(!capture.enabled&&!debugConnected()&&!capture.count&&!debugTake(&cmd,&id));

    // Re-establish a valid direct session before pulling the ring.
    packet[12]=87;incoming(0,nullptr,packet,40);CHECK(directTake(frame));
    memcpy(packet+12,"RG12",4);packet[20]=1;
    packet[0]=0;incoming(0,nullptr,packet,40);CHECK(!ringTake(frame));
    packet[0]=42;incoming(0,nullptr,packet,40);CHECK(ringConnected()&&ringTake(frame)&&frame[8]==1);
    debugDisconnect(0);CHECK(!ringConnected());
    Ring a;CHECK(a.start(55,1797711111000ULL,0xfffffff0,true));
    CHECK(!ringConnected()&&a.recordingState()==2);
    CHECK(!directTake(frame));
    CHECK(!a.start(56,1797711111001ULL,0,true)&&a.active==55);
    uint8_t raw[60]={0,255,1},mesh[24]={2,1,1,0,24,40};
    mesh[16]=156;mesh[17]=255;mesh[18]=8;
    a.add(3,10,raw,3);a.add(5,20,mesh,24);
    a.add(4,30,raw,3);a.add(6,40,mesh,24);
    CHECK(a.active==55&&a.next==6);
    CHECK(a.began==0xfffffff0);
    a.request(42,0);
    a.transmit([](const uint8_t*,unsigned){return false;});CHECK(a.status&&a.cursor==1);
    while(a.token)a.transmit(stream);
    // Loss of the BLE link does not end capture, and the next request resumes.
    uint8_t mismatch[]={3,6,0x2a,0x2b};a.add(7,55,mismatch,4);a.stop(60);a.poll(61);
    CHECK(!a.active&&a.next==8&&a.oldest()==1&&a.recordingState()==0);
    Ring reboot;reboot.mount();CHECK(reboot.next==8&&reboot.oldest()==1);
    reboot.request(43,6);while(reboot.token)reboot.transmit(stream);
    for(unsigned n=0;n<40;n++){
        CHECK(reboot.start(60+n,1797711111000ULL+n*2000,n*2000));
        reboot.add(3,n*2000,raw,60);reboot.stop(n*2000+100);reboot.poll(n*2000+101);
        CHECK(!reboot.error);
    }
    Ring wrapped;wrapped.mount();CHECK(wrapped.next==128&&wrapped.oldest()==32&&wrapped.seek(4)==32);
    CHECK(!wrapped.locate(31)&&wrapped.locate(32)&&wrapped.locate(127));
    // Simulated interrupted write. A damaged page must not be sent over BLE.
    flash[8][33]^=8;
    Ring lost;lost.mount();CHECK(lost.next==125&&!lost.locate(127));
    CHECK(lost.start(777,1797711111000ULL,0));
    CHECK(lost.recordingState()==1);
    lost.poll(119999);CHECK(!lost.pending);
    lost.poll(120000);CHECK(lost.pending);lost.poll(120001);CHECK(!lost.pending);
    for(int i=0;i<180;i++){lost.add(3,120002+i,raw,60);lost.poll(120002+i);}
    CHECK(!lost.error&&lost.active==777);
    lost.stop(120500);lost.poll(120501);CHECK(!lost.error);
    clockMs+=21599999u;directTick();CHECK(directActive()&&!Bluefruit.closed);
    ++clockMs;directTick();CHECK(!directActive()&&Bluefruit.closed&&Bluefruit.Advertising.stopped);
    CHECK(!expected[0]);incoming(0,nullptr,packet,40);CHECK(!directTake(frame));
    CHECK(lost.start(778,1797711111000ULL,0,true));
    CHECK(!directActive()&&lost.recordingState()==2);
    lost.poll(21600001);lost.poll(21600002);
    CHECK(lost.active==778&&!directActive());
    lost.poll(0xfffffff0);lost.add(3,0xfffffff0,raw,3);
    lost.poll(10);lost.add(3,10,raw,3);lost.poll(12);
    uint8_t encoded[96];CHECK(lost.encode(lost.next-1,encoded)==36);
    uint64_t wall;memcpy(&wall,encoded+25,8);
    CHECK(wall==((1ULL<<48)|1797711111000ULL)&&encoded[21]==10);
    lost.stop(15);lost.poll(16);
    CHECK(!lost.active&&!lost.error&&!directActive());
    // Exercise the same start, BLE polling, power recovery and stop functions as the board.
    Receiver remote;
    remote.archivePoll(1);CHECK(!remote.archive.active);
    CHECK(remote.beginArchive(789,1797711111000ULL,2,true));
    remote.archivePoll(21600003);remote.archivePoll(21600004);
    CHECK(!directActive()&&remote.capture.enabled&&savedPeer==77&&remote.archive.active==789);
    CHECK(!remote.beginArchive(790,1797711111000ULL,21600005,true));
    Receiver restarted;
    restarted.archivePoll(1);
    CHECK(restarted.capture.enabled&&restarted.archive.active&&restarted.archive.utc==1);
    restarted.capture.receive(0x24,11);restarted.archivePoll(43200000);
    CHECK(restarted.archive.active&&restarted.stopArchive(43200001));
    CHECK(!savedPeer&&!restarted.capture.enabled&&!restarted.archive.active);
    Receiver stopped;
    stopped.archivePoll(1);CHECK(!stopped.archive.active&&!stopped.capture.enabled);
    CHECK(stopped.beginArchive(791,1797711111000ULL,2,false));
    stopped.archivePoll(21600003);
    CHECK(stopped.capture.enabled&&stopped.archive.active==791&&stopped.stopArchive(21600004));
    w447ota::open=controlMode=true;opened=clockMs;
    directEnd();clockMs+=502;directTick();CHECK(!directActive()&&!w447ota::open);
    w447ota::open=true;opened=clockMs;CHECK(!directActive()&&otaAlive());
    clockMs+=300000;CHECK(!otaAlive());
    return 0;
}
'''
with TemporaryDirectory() as tmp:
    source=Path(tmp)/'lease.cpp'
    target=source.with_suffix('.elf')
    source.write_text(stub+body+tests.replace('// PRODUCTION_RECORDING',recording),encoding='utf-8')
    sp.run(['arm-none-eabi-g++','-mcpu=cortex-m4','-mthumb','-Os','-std=c++17',
            '-DHELTEC_T114','-fno-exceptions','-fno-rtti','-nostartfiles','-Wl,-Ttext=0x10000',
            '-Wl,-e,tests','-I'+str(src),str(source),'-o',str(target)],check=True)
    with target.open('rb') as exe:
        elf=ELFFile(exe)
        cpu=Uc(UC_ARCH_ARM,UC_MODE_THUMB|UC_MODE_MCLASS)
        cpu.mem_map(0,0x100000)
        for seg in elf.iter_segments():
            if seg['p_type']=='PT_LOAD':
                cpu.mem_write(seg['p_vaddr'],seg.data())
        cpu.reg_write(UC_ARM_REG_SP,0xf0000)
        cpu.reg_write(UC_ARM_REG_LR,0xe0001)
        cpu.emu_start(elf.header.e_entry|1,0xe0000,count=30000000)
        assert cpu.reg_read(UC_ARM_REG_PC)==0xe0000
        rc=cpu.reg_read(UC_ARM_REG_R0)
        if rc:raise AssertionError((rc,source.read_text().splitlines()[rc-1]))
        if __import__('os').environ.get('WB_RING_FIXTURE'):
            addr=elf.get_section_by_name('.symtab').get_symbol_by_name('example')[0]['st_value']
            Path(__import__('os').environ['WB_RING_FIXTURE']).write_bytes(cpu.mem_read(addr,1024))
        print('PASS persistent recording, manual stop, restart, ring persistence, wrap, corrupt page, auto resume, LoRa and UART, capture authorization, unknown bytes, overflow, stop, disconnect, TTL, 6h boundary across timer wrap, manual shutdown, ticket, authentication level, OTA separation')
