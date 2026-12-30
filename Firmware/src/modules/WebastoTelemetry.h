#pragma once
#include "WBusController.h"

namespace webasto {
// R16 is an explicit opt-in on authenticated one-shot reads. The existing
// 4-byte Reading and all earlier clients keep their original wire format.
inline unsigned powerTail(const Frame &f,const Reading *value,const OneShot *sample,uint8_t *dest){
    if(f.command!=Sample||f.phase!=Result||!readTag(f)||memcmp(f.token+6,"P16",3)||
       !value||!value->millivolts||!sample||sample->kind!=Sample||sample->heatRaw==0xffff)return 0;
    dest[0]=uint8_t(sample->heatRaw);dest[1]=uint8_t(sample->heatRaw>>8);
    return 2;
}

// One short-lived request, never a cached sensor value. Only a read may wait.
// The controller remains the sole arbiter for bus silence, STOP and keepalive.
inline bool diagnostic17(const Frame &f){
    return f.version==4 && (f.command==Hours||f.command==Errors) &&
        readTag(f) && !memcmp(f.token+3,"D17",3) && f.token[6]<=1;
}
inline bool bothReads(const Frame &f){
    return diagnostic17(f)&&f.command==Hours&&f.token[6]==1;
}
// Compact combined reply: header, 8 bytes of hours, count + up to 29 fault pairs.
inline unsigned diagnosticTail(const Frame &f,const OneShot &q,const uint8_t *hours,uint8_t *out){
    if(!bothReads(f)||f.phase!=Result||q.kind!=Errors||!q.length||
       q.length>sizeof q.data||q.length!=1u+2u*q.data[0])return 0;
    memcpy(out,hours,8);memcpy(out+8,q.data,q.length);return 8+q.length;
}
struct SampleQueue {
    Frame pending{};
    uint32_t queuedAt=0;
    bool running=false;
    bool full() const {return pending.transaction!=0;}
    void clear(){pending=Frame{};}
    bool offer(const Frame &f,uint32_t now,bool active,uint32_t wait){
        const bool diagnostic=f.version==4&&(f.command==Hours||f.command==Errors);
        if(full()||(f.command!=Sample&&!diagnostic)||!directRead(f)||!wait||wait>((active||diagnostic17(f))?20000u:11000u))return false;
        pending=f;queuedAt=now;running=active;return true;
    }
    bool expired(uint32_t now) const {return uint32_t(now-queuedAt)>=((running||diagnostic17(pending))?25000u:12000u);}
    static uint32_t delay(uint32_t now,uint32_t last){
        uint32_t elapsed=now-last;
        return elapsed>=20000u?0:20000u-elapsed;
    }
};

// Fixed-size, allowlisted archive entry. Never copy a BLE ticket, PIN,
// identity, key or unfiltered payload. Version 4 denotes the direct route.
struct EventRecord {
    uint8_t bytes[24]={};
    void command(const Frame &f,bool rx,int16_t rssi,float snr,const Reading *value,const OneShot *sample){
        bytes[0]=f.version;bytes[1]=f.command;bytes[2]=f.phase;bytes[3]=f.outcome;
        bytes[4]=f.temperature;bytes[5]=f.duration;bytes[6]=f.reserved;
        memcpy(bytes+8,&f.remaining,4);
        memcpy(bytes+12,&f.transaction,4);
        if(rx&&f.version!=4){
            int16_t quarterDb=int16_t(snr*4);
            memcpy(bytes+16,&rssi,2);memcpy(bytes+18,&quarterDb,2);
        }else if(!rx&&value&&f.command==Sample&&f.phase==Result){
            bytes[7]=1;memcpy(bytes+20,value,4);
            if(value->millivolts&&sample&&sample->kind==Sample&&sample->heatRaw!=0xffff){
                bytes[7]=2;memcpy(bytes+16,&sample->heatRaw,2);
            }
        }
    }
    void bluetooth(uint8_t event,uint8_t status){
        bytes[0]=4;bytes[1]=0;bytes[2]=event;bytes[3]=status;
    }
};
}
