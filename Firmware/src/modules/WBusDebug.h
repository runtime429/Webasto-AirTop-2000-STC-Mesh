#pragma once
#include <stdint.h>
#include <string.h>

namespace webasto {
// Never interpret a bus byte as a command. BLE diagnostics are an independent stream.
struct WBusDebug {
    enum Kind : uint8_t { Start=1, Stop=2, Rx=3, Tx=4, Alive=5 };
    struct Block { uint8_t bytes[81]; uint8_t length; };
    static constexpr unsigned slots=24;
    Block queue[slots]{};
    unsigned head=0,count=0;
    uint32_t session=0,sequence=0,renewed=0,lastByte=0;
    bool enabled=false;
    void *context=nullptr;
    void (*sink)(void *,uint8_t,uint32_t,const uint8_t *,unsigned)=nullptr;
    uint8_t rx[64]{},used=0;
    uint32_t firstByte=0;
    void reset(){
        enabled=false;session=sequence=0;head=count=used=0;
        memset(queue,0,sizeof queue);memset(rx,0,sizeof rx);
    }
    void push(uint8_t kind,uint32_t now,const uint8_t *bytes=nullptr,unsigned n=0){
        if(!session||n>64)return;
        if(sink){if(kind==Rx||kind==Tx)sink(context,kind,now,bytes,n);return;}
        // On overload retain the most recent data, including the stop acknowledgement.
        if(count==slots){head=(head+1)%slots;--count;}
        Block &b=queue[(head+count++)%slots];
        memcpy(b.bytes,"DB11",4);
        memcpy(b.bytes+4,&session,4);b.bytes[8]=kind;
        memcpy(b.bytes+9,&sequence,4);++sequence;
        memcpy(b.bytes+13,&now,4);
        if(n)memcpy(b.bytes+17,bytes,n);
        b.length=17+n;
    }
    void flush(){
        if(used){push(Rx,firstByte,rx,used);used=0;}
    }
    void control(uint8_t cmd,uint32_t id,uint32_t now){
        if(!id)return;
        if(cmd==Start&&!enabled){
            reset();session=id;enabled=true;renewed=now;push(Start,now);
        }else if(enabled&&id==session){
            flush();
            if(cmd==Stop){push(Stop,now);enabled=false;}
            else if(cmd==Alive||cmd==Start){renewed=now;push(Alive,now);}
        }
    }
    void receive(uint8_t b,uint32_t now){
        if(!enabled)return;
        if(used&&uint32_t(now-lastByte)>=30)flush();
        if(!used)firstByte=now;
        lastByte=now;rx[used++]=b;
        if(used==(sink?60:sizeof rx))flush();
    }
    void transmit(const uint8_t *p,unsigned n,uint32_t now){
        if(!enabled)return;
        flush();push(Tx,now,p,n);
    }
    void tick(bool connected,uint32_t now){
        if(!session)return;
        if(!connected||uint32_t(now-renewed)>=16000){reset();return;}
        if(used&&uint32_t(now-lastByte)>=30)flush();
    }
    template<class Send> void drain(Send send){
        if(!count)return;
        Block &b=queue[head];
        if(send(b.bytes,b.length)){
            memset(&b,0,sizeof b);head=(head+1)%slots;--count;
            if(!enabled&&!count)reset();
        }
    }
};
}
