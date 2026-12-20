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
#define BLE_CONN_HANDLE_INVALID 65535
#define NRF_SUCCESS 0
#define __DMB() __asm__ volatile ("dmb")
static uint32_t clockMs;
uint32_t millis(){return clockMs;}
static uint8_t level=3;
struct ble_gap_conn_sec_t {struct {uint8_t sm,lv;} sec_mode;uint8_t encr_key_size;};
int sd_ble_gap_conn_sec_get(uint16_t h,ble_gap_conn_sec_t* out){
    *out={{1,level},16};return h==0?0:1;
}
struct BLEService { constexpr BLEService(const char*){} };
struct BLECharacteristic {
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
tests=r'''
#define CHECK(x) if(!(x))return __LINE__
extern "C" int tests(){
    uint8_t frame[28],packet[40]={},ota[16]={'W','8','!','T'};
    clockMs=0xffff0000u;
    w447ota::open=controlMode=installed=true;
    opened=clockMs;expected[0]=ota[4]=42;packet[12]=87;
    CHECK(directActive());
    incoming(0,nullptr,packet,40);CHECK(!directTake(frame));
    packet[0]=42;level=2;incoming(0,nullptr,packet,40);CHECK(!directTake(frame));
    level=3;incoming(0,nullptr,packet,39);CHECK(!directTake(frame));
    incoming(0,nullptr,packet,40);CHECK(directTake(frame)&&frame[0]==87&&!directTake(frame));
    control(0,nullptr,ota,16);CHECK(approved==BLE_CONN_HANDLE_INVALID);
    clockMs+=21599999u;directTick();CHECK(directActive()&&!Bluefruit.closed);
    ++clockMs;directTick();CHECK(!directActive()&&Bluefruit.closed&&Bluefruit.Advertising.stopped);
    CHECK(!expected[0]);incoming(0,nullptr,packet,40);CHECK(!directTake(frame));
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
    source.write_text(stub+body+tests,encoding='utf-8')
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
        cpu.emu_start(elf.header.e_entry|1,0xe0000,count=2000000)
        assert cpu.reg_read(UC_ARM_REG_PC)==0xe0000
        rc=cpu.reg_read(UC_ARM_REG_R0)
        if rc:raise AssertionError((rc,source.read_text().splitlines()[rc-1]))
        print('PASS 6h boundary across timer wrap, manual shutdown, ticket, authentication level, OTA separation')
