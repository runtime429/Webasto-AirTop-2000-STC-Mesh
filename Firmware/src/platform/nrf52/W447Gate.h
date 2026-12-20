#pragma once
#include <stdint.h>

namespace w447 {
struct Enrollment {
    uint32_t opened=0, pulse=0;
    bool pending=false, used=false;
    void arm(uint32_t now) { opened=pulse=now; used=false; pending=true; }
    void cancel() { pending=false; }
    bool live(uint32_t now,bool usb) {
        if (!usb || uint32_t(now-opened)>=90000 || uint32_t(now-pulse)>=6000) cancel();
        return pending;
    }
    void keep(uint32_t now,bool usb) { if(live(now,usb))pulse=now; }
    bool start(uint32_t now,bool usb,bool bond) {
        if (!live(now,usb)||used||!bond) return false;
        used=true;
        return true;
    }
    bool finish(uint32_t now,bool usb,bool bonded,bool authenticated) {
        bool ok=live(now,usb)&&used&&bonded&&authenticated;
        cancel();
        return ok;
    }
};
}
