#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
struct Storage {
    uint8_t bytes[144];
    size_t used;
    bool exists(const char *){return used!=0;}
    void remove(const char *){used=0;}
} InternalFS;
namespace Adafruit_LittleFS_Namespace {
enum Mode { FILE_O_READ,FILE_O_WRITE };
struct File {
    size_t pos=0;
    File(const char*,Mode,Storage&){}
    explicit operator bool() const {return true;}
    size_t size(){return InternalFS.used;}
    size_t read(uint8_t *buf,size_t n){
        if(pos+n>size())return 0;
        memcpy(buf,InternalFS.bytes+pos,n);pos+=n;return n;
    }
    size_t write(const uint8_t *buf,size_t n){
        if(pos+n>sizeof(InternalFS.bytes))return 0;
        memcpy(InternalFS.bytes+pos,buf,n);pos+=n;InternalFS.used=pos;return n;
    }
    void close(){}
};
}
