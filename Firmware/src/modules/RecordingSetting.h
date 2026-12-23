#pragma once
#include <InternalFileSystem.h>

namespace webasto {
struct RecordingSetting {
    // A separate LittleFS setting survives power cuts even before a ring page fills.
    // It changes only on explicit start/stop, never per captured byte.
    static constexpr const char *path="/atrec13";
    bool enabled(uint32_t peer)const {
        if(!peer||!InternalFS.exists(path))return false;
        Adafruit_LittleFS_Namespace::File f(path,Adafruit_LittleFS_Namespace::FILE_O_READ,InternalFS);
        if(!f)return false;
        uint32_t marker[2]{};
        bool valid=f.size()==sizeof(marker)&&f.read((uint8_t*)marker,sizeof(marker))==sizeof(marker)
                   &&marker[0]==peer&&marker[1]==~peer;
        f.close();return valid;
    }
    bool disable(){
        if(InternalFS.exists(path))InternalFS.remove(path);
        return !InternalFS.exists(path);
    }
    bool enable(uint32_t peer){
        if(enabled(peer))return true;
        if(!peer||!disable())return false;
        Adafruit_LittleFS_Namespace::File f(path,Adafruit_LittleFS_Namespace::FILE_O_WRITE,InternalFS);
        if(!f)return false;
        uint32_t marker[]={peer,~peer};
        bool ok=f.write((const uint8_t*)marker,sizeof(marker))==sizeof(marker);
        f.close();
        if(ok&&enabled(peer))return true;
        disable();return false;
    }
};
}
