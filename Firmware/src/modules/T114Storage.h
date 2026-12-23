#pragma once
#include "RecordingSetting.h"
#include <flash/flash_nrf5x.h>
#include <atomic>

extern "C" {
extern uint8_t __etext[],__data_start__[],__data_end__[],__flash_arduino_start[],__flash_arduino_end[];
}
namespace webasto {
// Reserved application tail. Neither LittleFS (0xed000) nor the bootloader (0xf4000) is part of it.
struct T114Storage : RecordingSetting {
    static constexpr uint32_t base=0xcd000,limit=0xed000;
    static_assert(FLASH_NRF52_PAGE_SIZE==4096&&limit-base==32*4096,"unexpected geometry");
    bool available()const {
        return uintptr_t(__flash_arduino_start)==0x26000&&uintptr_t(__flash_arduino_end)==0xed000&&
            uintptr_t(__etext)+uintptr_t(__data_end__)-uintptr_t(__data_start__)<=base&&
            NRF_FICR->CODEPAGESIZE==4096&&NRF_FICR->CODESIZE==256;
    }
    const void *read(unsigned slot)const {return reinterpret_cast<const void*>(base+4096*slot);}
    std::atomic<int> state{0};
    uint32_t destination=0;
    const void *data=nullptr;
    TaskHandle_t task=nullptr;
    static void worker(void *context){
        auto &s=*static_cast<T114Storage*>(context);
        for(;;){
            ulTaskNotifyTake(pdTRUE,portMAX_DELAY);
            if(s.state.load()!=2)continue;
            bool ok=false;
            uint32_t dst=s.destination;
            if(s.available()&&dst>=base&&dst<=limit-4096&&!(dst&4095)){
                // Coordinate with every user of the BSP's single shared flash cache.
                InternalFS._lockFS();
                flash_nrf5x_flush();
                int n=flash_nrf5x_write(dst,s.data,4096);
                flash_nrf5x_flush();
                ok=n==4096&&!memcmp(reinterpret_cast<const void*>(dst),s.data,4096);
                InternalFS._unlockFS();
            }
            s.state.store(ok?1:-1);
        }
    }
    bool submit(unsigned slot,const void *page){
        if(!available()||slot>=32||!page||state.load()!=0)return false;
        if(!task&&xTaskCreate(worker,"WBusFlash",768,this,tskIDLE_PRIORITY+1,&task)!=pdPASS)return false;
        destination=base+slot*4096;data=page;state.store(2);
        xTaskNotifyGive(task);return true;
    }
    int result(){
        int value=state.load();
        if(value==2)return 0;
        state.store(0);return value;
    }
};
}
