#pragma once
#include <stdint.h>
#include <string.h>
#include "Throttle.h"

namespace webasto {
inline bool due(uint32_t since, uint32_t duration)
{
    return !Throttle::isWithinTimespanMs(since, duration);
}
enum Command : uint8_t { None, Heat, Stop, Status, Sample, Adjust, Info, ListenOnBoot, Update, DirectOn, DirectOff, Hours, Errors, RecordOn, RecordOff };
inline bool recorder(uint8_t command){return command==RecordOn||command==RecordOff;}
enum Phase : uint8_t { Open = 1, Challenge, Confirm, Result };
enum Outcome : uint8_t { Pending, Accepted, Stopped, Busy, Failure, Idle, Active, Uncertain, Cooling };
constexpr uint8_t minutes = 40, celsius = 24;
constexpr uint32_t durationMs = minutes * 60000UL;
struct Frame {
    uint8_t magic = 0x57, version = 1, phase = Open, command = None;
    uint32_t transaction = 0;
    uint8_t token[12] = {};
    uint8_t outcome = Pending, temperature = celsius, duration = minutes, reserved = 0;
    uint32_t remaining = 0;
    bool valid() const {
        if(version==3){
            for(uint8_t b:token)if(b)return false;
            return magic==0x57 && command==ListenOnBoot && phase==Open && transaction &&
                   !reserved && !outcome && !remaining && temperature==celsius && duration==minutes;
        }
        const bool legacy = version == 1 && command <= Status;
        const bool app = (version == 2 && (command <= Info || command == Update || command == DirectOn || command == DirectOff || recorder(command))) ||
                         (version == 4 && (command <= Info || command == DirectOff || command==Hours || command==Errors));
        const bool profile = app && (command == Heat || command == Adjust);
        return magic == 0x57 && (legacy || app) && command >= Heat && transaction &&
               (profile ? temperature>=5 && temperature<=35 && duration>=5 && duration<=120 :
                          temperature==celsius && duration==minutes) &&
               !reserved && phase >= Open && phase <= Result &&
               // RecordOn confirmation carries phone UTC seconds in the otherwise unused remaining field.
               (command==RecordOn && phase==Confirm ?
                    !outcome && remaining>=1577836800u && remaining<4102444800u :
                    outcome <= Cooling && (phase == Result || (!outcome && !remaining)));
    }
    bool radioInput() const {
        return version!=4 && valid() && (command<=DirectOff || recorder(command));
    }
    bool wantsRecorderStatus() const {
        return version==2 && (command==Sample||command==Status||command==Info) &&
               token[0]=='R' && token[1]=='5' && token[2]<=1 && !memcmp(token+3,"R13",3);
    }
    bool matches(const Frame &other) const {
        return version==other.version && temperature==other.temperature && duration==other.duration &&
               command == other.command && transaction == other.transaction && !memcmp(token, other.token, sizeof(token));
    }
};
static_assert(sizeof(Frame) == 28, "Wire format v1");

// A one-way, PKI-only power-up notice. Meshtastic handles transport ACKs.
// It must never enter the control handshake or advance an existing request.
struct StartupNotice {
    bool sent=false;
    uint32_t initializedAt=0;
    bool make(uint32_t now,uint32_t nonce,Frame &f){
        if(sent || !nonce || uint32_t(now-initializedAt)<1000)return false;
        f=Frame{};f.version=3;f.command=ListenOnBoot;f.transaction=nonce;
        sent=true;
        return true;
    }
};
struct StartupWindow {
    uint32_t seen[16]={};
    uint8_t cursor=0;
    bool take(const Frame &f){
        if(f.command!=ListenOnBoot||!f.valid())return false;
        for(auto id:seen)if(id==f.transaction)return false;
        seen[cursor]=f.transaction;
        cursor=(cursor+1)%16;
        return true;
    }
};

// R5 extends only v2 Open for authenticated reads. An R4 peer replaces
// the request token with its challenge and continues the legacy exchange.
inline bool readTag(const Frame &f) {
    return (f.version==2 || f.version==4) &&
           (f.command==Sample || f.command==Status || f.command==Info || f.command==Hours || f.command==Errors) &&
           f.token[0]=='R' && f.token[1]=='5' && f.token[2]<=1;
}
inline bool directRead(const Frame &f) {
    return f.valid() && f.phase==Open && readTag(f);
}
struct ReadWindow {
    // Suppress repeated radio deliveries. No sensor results or keys retained.
    uint32_t ids[32]={};
    uint8_t cursor=0;
    bool take(const Frame &f) {
        if(!directRead(f))return false;
        for(auto id:ids)if(id==f.transaction)return false;
        ids[cursor]=f.transaction;
        cursor=(cursor+1)%32;
        return true;
    }
};

// Only the app requests one reading. No periodic W-Bus timer or sample history.
enum EndReason : uint8_t { NoReason, TakenOver, BusFault, TimedOut, StopConfirmed, StartFailed };
struct Reading {
    uint8_t tempPlus50=255, flame=255;
    uint16_t millivolts=0;
};
struct Report { Frame header; Reading reading; };
static_assert(sizeof(Report)==32, "App result");
struct OneShot {
    bool waiting=false, echo=false;
    uint32_t sent=0;
    // Only the two read-only diagnostic indexes are selectable. No arbitrary W-Bus writes.
    uint8_t kind=Sample, data[59]={}, length=0;
    uint16_t heatRaw=0xffff;
    uint8_t op() const { return kind==Errors?0x56:0x50; }
    uint8_t index() const { return kind==Errors?1:kind==Hours?6:5; }
    void request(uint8_t *msg) const {
        msg[0]=0x24;msg[1]=3;msg[2]=op();msg[3]=index();
        msg[4]=msg[0]^msg[1]^msg[2]^msg[3];
    }
    bool begin(uint32_t now,uint8_t type=Sample) {
        if(type!=Sample && type!=Hours && type!=Errors)return false;
        if (waiting) return false;
        kind=type; length=0; heatRaw=0xffff; memset(data,0,sizeof(data));waiting=true; echo=false; sent=now; return true;
    }
    bool parse(const uint8_t *b, unsigned n, Reading &out) {
        if (!waiting || due(sent,850)) return false;
        if (n==5 && b[0]==0x24 && b[2]==op() && b[3]==index()) echo=true;
        if(kind!=Sample){
            if(!echo||n<6||n>64||b[0]!=0x42||b[2]!=(op()|128)||b[3]!=index()||n!=unsigned(b[1])+2)return false;
            if(kind==Hours && (n!=13 || b[6]>=60 || b[9]>=60))return false;
            if(kind==Errors && (b[4]>29 || n!=6u+2u*b[4]))return false;
            memcpy(data,b+4,n-5);length=n-5;waiting=false;
            return true;
        }
        if (!echo || n!=13 || b[0]!=0x42 || b[2]!=0xd0 || b[3]!=5) return false;
        uint16_t mv=(uint16_t(b[5])<<8)|b[6];
        if (mv<6000 || mv>18000 || b[4]<10 || b[4]>135) return false;
        heatRaw=uint16_t(b[8])<<8|b[9];
        out={b[4],uint8_t(b[7]<=1?b[7]:255),mv};
        waiting=false;
        return true;
    }
};

struct Gate {
    Frame pending{};
    uint32_t issued = 0;
    bool live = false;
    bool valid() const { return live && !due(issued, 18000); }
    bool consume(const Frame &f) {
        if (!valid() || f.phase != Confirm || !f.matches(pending)) return false;
        live = false;
        return true;
    }
};

struct Button {
    bool raw = false, stable = false, armed = false, fired = false, firstTap = false;
    uint32_t changed = 0, down = 0, released = 0;
    Command poll(bool pressed, uint32_t now) {
        if (pressed != raw) { raw = pressed; changed = now; }
        if (!armed) {
            if (!pressed && due(changed, 80)) armed = true;
            return None;
        }
        if (stable != raw && due(changed, 35)) {
            stable = raw;
            if (stable) {
                down = changed;
                fired = false;
            } else if (!fired) {
                if (uint32_t(changed - down) >= 2000) { firstTap = false; return Heat; }
                if (firstTap) { firstTap = false; return Stop; }
                firstTap = true;
                released = now;
            }
        }
        if (stable && raw && !fired && due(down, 2000)) {
            fired = true;
            firstTap = false;
            return Heat;
        }
        if (firstTap && !stable && !raw && due(released, 450)) {
            firstTap = false;
            return Status;
        }
        return None;
    }
};
} // namespace webasto
