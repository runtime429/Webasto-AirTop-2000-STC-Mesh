#pragma once
#include "WebastoLink.h"

namespace webasto {
// NCV7329 tENABLE and tDISABLE are each at most 55 us.
template<class Pins> void linSleep(Pins &pins, bool fromStandby) {
    if (fromStandby) {
        pins.recessive();
        pins.enable(true);
        pins.settle();
    }
    pins.enable(false);
    pins.settle();
    pins.releaseTx();
}

struct Parser {
    uint8_t bytes[64] = {};
    uint8_t count = 0;
    template<class Receive> void push(uint8_t b, Receive receive) {
        bytes[count++] = b;
        while (count) {
            uint8_t a = bytes[0];
            bool known = a == 0x24 || a == 0x42 || a == 0x34 || a == 0x43 || a == 0x33;
            if (known && count < 2) return;
            if (known && bytes[1] >= 2 && bytes[1] <= sizeof(bytes)-2) {
                unsigned n = bytes[1] + 2;
                if (count < n) return;
                uint8_t sum = 0;
                for (unsigned i=0; i<n; ++i) sum ^= bytes[i];
                if (!sum) {
                    receive(bytes,n);
                    count -= n;
                    memmove(bytes,bytes+n,count);
                    continue;
                }
            }
            --count;
            memmove(bytes,bytes+1,count);
        }
    }
};

enum State : uint8_t { Sleep, Listen, Quiet, Wake, CheckWake, Ready, Starting, Running, Refresh, Keep, Stopping, Lockout, Fault };

constexpr uint32_t busSilenceMs=17000UL;
// Local reuse policy, not an asserted heater sleep timeout. Never credit this
// interval towards Quiet. Only the original startup watch can transfer credit.
constexpr uint32_t wakeReuseMs=45000UL;
constexpr uint32_t startupListenMs=20UL*60UL*1000UL;
struct BusWatch {
    uint32_t opened=0,quietSince=0;
    bool listening=false,resume=false;
    bool expired(uint32_t now) const {return uint32_t(now-opened)>=startupListenMs;}
    uint32_t credit(uint32_t now) const {
        if(!listening || expired(now))return 0;
        uint32_t span=now-quietSince;
        return span<busSilenceMs?span:busSilenceMs;
    }
    void clear(){listening=resume=false;}
};

// Shared, checksum-inclusive frames for wake-up. Never relax the start gate for a read.
namespace WakeFrames {
constexpr uint8_t WAKE[] = {0x24,4,0x50,0x30,0x3a,0x7a};
constexpr uint8_t INIT[] = {0x33,5,0xd0,0x3a,3,0xf5,0x2a};
constexpr uint8_t PROBE[] = {0x34,4,0x50,0x30,0x3a,0x6a};
constexpr uint8_t ACK[] = {0x43,4,0x7f,0x50,0x11,0x79};
// Observed reply to address 2. It permits a read only, never a heater start.
constexpr uint8_t SHORT_REPLY[] = {0x42,4,0x7f,0x50,0x11,0x78};
constexpr uint32_t shortWindowMs=500;
template<unsigned N> inline bool is(const uint8_t *p, unsigned n, const uint8_t (&expected)[N]) {
    return n == N && !memcmp(p, expected, N);
}
}

// A missing reading uses the otherwise invalid flame byte. R6 apps still see 0 mV.
enum class ReadError : uint8_t {
    Busy=0x81, Cooldown, Traffic, LineLow, NoEcho, NoInit, NoProbe, NoAck,
    Sequence, NoSensorEcho, NoSensor, BadSensor, Interrupted, Partial
};
inline Reading missing(ReadError error) { return {255,static_cast<uint8_t>(error),0}; }

// The read-only path allows one wake and a fixed read, optionally Hours then Errors.
template<class IO> struct IdleProbe {
    enum Stage : uint8_t { Off, Silence, Echo, Init, Probe, Ack, Settle, Sensor };
    Stage stage=Off;
    uint8_t deviation[4]{};
    IO &io;
    OneShot sample{};
    uint8_t kind=Sample;
    bool pairedRead=false,secondRead=false;
    uint8_t hours[8]{};
    Reading value{};
    Parser parser{};
    bool done=false, limited=false, verifiedWake=false;
    uint32_t began=0,last=0,ended=0,wakeSent=0;
    bool shortAllowed=false,shortSeen=false;
    explicit IdleProbe(IO &port):io(port){}
    bool busy() const { return stage!=Off; }
    bool coolingDown() const { return limited && !due(ended,20000); }
    bool begin(uint32_t now,bool powered=false,uint32_t observed=0,uint8_t type=Sample,bool both=false){
        if(busy()||done||coolingDown())return false;
        if(type!=Sample&&type!=Hours&&type!=Errors)return false;
        if(both&&type!=Hours)return false;
        pairedRead=both;secondRead=false;
        shortAllowed=false;shortSeen=false;verifiedWake=false;deviation[0]=0;
        kind=type;value=Reading{};sample=OneShot{};parser.count=0;
        began=now-(powered&&observed<=busSilenceMs?observed:0);last=now;
        stage=Silence;if(!powered)io.power(true);return true;
    }
    void finish(uint32_t now,bool release=true,ReadError error=ReadError::Interrupted){
        if(!busy())return;
        if(!value.millivolts && !sample.length)value=missing(error);
        if(release)io.power(false);
        stage=Off;ended=now;limited=true;done=true;
    }
    void fail(uint32_t now,ReadError error){finish(now,true,error);}
    ReadError timeout() const {
        if(parser.count)return ReadError::Partial;
        switch(stage){
        case Echo:return ReadError::NoEcho;
        case Init:return ReadError::NoInit;
        case Probe:return ReadError::NoProbe;
        case Ack:return ReadError::NoAck;
        case Sensor:return sample.echo?ReadError::NoSensor:ReadError::NoSensorEcho;
        default:return ReadError::Traffic;
        }
    }
    bool expired() const {
        if(secondRead)return due(began,27000) || (stage==Sensor && due(sample.sent,850));
        return due(began,25000) || (stage==Sensor ? due(sample.sent,850) : due(began,24000));
    }
    void feed(uint8_t b,uint32_t now){
        if(!busy())return;
        if(stage==Silence||stage==Settle){fail(now,ReadError::Traffic);return;}
        if(expired()||(parser.count&&due(last,150))){fail(now,timeout());return;}
        last=now;
        if(stage==Init&&!parser.count&&!b){shortAllowed=false;return;} // wake break
        if(stage==Sensor){
            uint8_t request[5];sample.request(request);
            const uint8_t response[]={0x42,11,uint8_t(sample.op()|128),sample.index()};
            unsigned i=parser.count;
            if(!sample.echo && (i>=5||b!=request[i])){fail(now,ReadError::NoSensorEcho);return;}
            if(sample.echo&&i<4){
                bool ok=kind==Errors&&i==1 ? (b>=4&&b<=62&&!(b&1)) : b==response[i];
                if(!ok){fail(now,ReadError::BadSensor);return;}
            }
            bool end=sample.echo && i>=2 && i==unsigned(parser.bytes[1])+1;
            parser.push(b,[&](const uint8_t *p,unsigned n){
                if(sample.parse(p,n,value)){
                    if(pairedRead&&kind==Hours){
                        memcpy(hours,sample.data,sizeof hours);
                        sample=OneShot{};kind=Errors;secondRead=true;
                        // The same W-Bus session remains open. Any traffic during
                        // the 500 ms settle period aborts the second request.
                        stage=Settle;return;
                    }
                    // A read never starts the heater. An active/unknown flame cannot
                    // qualify a SAMPLE for the one-shot R14 shortcut.
                    // A diagnostic reply after a short wake does not attest flame state.
                    verifiedWake=kind==Sample?value.flame==0:!shortSeen&&!pairedRead;
                    finish(now,!verifiedWake);
                }
                else if(n!=5)fail(now,ReadError::BadSensor);
            });
            if(stage==Sensor&&end)fail(now,ReadError::BadSensor);
            return;
        }
        // The W447 can repeat INIT before MultiControl sends PROBE. The original deadline stays fixed.
        using namespace WakeFrames;
        if(stage==Init && shortAllowed &&
           (parser.count?parser.bytes[0]:b)==SHORT_REPLY[0]){
            if(uint32_t(now-wakeSent)>=shortWindowMs || b!=SHORT_REPLY[parser.count]){
                fail(now,ReadError::Sequence);return;
            }
            parser.bytes[parser.count++]=b;
            if(parser.count==sizeof SHORT_REPLY){shortSeen=true;parser.count=0;stage=Settle;}
            return;
        }
        const bool repeat=stage==Probe && (parser.count?parser.bytes[0]:b)==INIT[0];
        const uint8_t *expected=stage==Echo?WAKE:stage==Init||repeat?INIT:stage==Probe?PROBE:ACK;
        if(b!=expected[parser.count]){
            deviation[0]=repeat?Init:stage;deviation[1]=parser.count;
            deviation[2]=expected[parser.count];deviation[3]=b;
            fail(now,ReadError::Sequence);return;
        }
        parser.bytes[parser.count++]=b;
        if(parser.count==expected[1]+2){
            parser.count=0;
            if(!repeat)stage=static_cast<Stage>(stage+1);
        }
    }
    void tick(uint32_t now,bool stop){
        if(!busy())return;
        if(stop){fail(now,ReadError::Interrupted);return;}
        if(expired()||(parser.count&&due(last,150))){fail(now,timeout());return;}
        if(stage==Silence&&due(began,busSilenceMs)){
            if(!io.lineClear()){fail(now,ReadError::LineLow);return;}
            wakeSent=now;shortAllowed=true;stage=Echo;io.write(WakeFrames::WAKE,sizeof(WakeFrames::WAKE));
        }else if(stage==Settle&&due(last,500)){
            if(!io.lineClear()||!sample.begin(now,kind)){fail(now,ReadError::LineLow);return;}
            uint8_t msg[5];sample.request(msg);
            stage=Sensor;io.write(msg,sizeof(msg));
        }
    }
};
template<class IO> struct Controller {
    IO &io;
    IdleProbe<IO> idle{io};
    // Private to a pending Heat handshake. Never report it as an app reading.
    IdleProbe<IO> startProbe{io};
    uint8_t wakeMatch=0;
    void beginStartProbe(uint32_t now){
        startProbe.parser.count=0;startProbe.value=Reading{};startProbe.sample=OneShot{};
        startProbe.done=startProbe.verifiedWake=false;
        startProbe.kind=Sample;startProbe.began=began;startProbe.last=now;
        startProbe.stage=IdleProbe<IO>::Settle;
        change(CheckWake,now);
    }
    BusWatch watch{};
    Parser parser{};
    State state = Sleep;
    uint32_t entered = 0, lastRx = 0, startTime = 0, lastKeep = 0, lastTx = 0, began = 0;
    uint8_t attempts = 0;
    bool echo = false, init = false, probe = false, faultStop = false;
    bool replyDue = false;
    Command request = None;
    uint8_t target=celsius, runtime=minutes, nextTarget=celsius, nextMinutes=minutes;
    EndReason reason=NoReason;
    uint32_t limit() const { return runtime*60000UL; }

    explicit Controller(IO &port):io(port){}
    bool owns() const { return state >= Starting && state <= Stopping; }
    bool powered() const { return watch.listening || idle.verifiedWake || idle.busy() || (state >= Listen && state <= Stopping); }
    void forgetWake(){
        if(!idle.verifiedWake)return;
        idle.verifiedWake=false;
        if(!powered())io.power(false);
    }
    void listenOnBoot(uint32_t now){
        if(state!=Sleep || watch.listening || idle.busy() || replyDue || idle.done || watch.resume)return;
        io.power(true);
        watch.opened=watch.quietSince=now;
        watch.listening=true;
    }
    void cancelWatch(){
        forgetWake();
        if(watch.listening)io.power(false);
        watch.clear();
    }
    bool readIdle(uint32_t now,uint8_t type=Sample,bool both=false){
        if(state!=Sleep||replyDue)return false;
        if(watch.listening && watch.expired(now))cancelWatch();
        if(watch.listening&&!io.lineClear()){forgetWake();watch.quietSince=now;return false;}
        if(!idle.begin(now,watch.listening,watch.credit(now),type,both))return false;
        watch.resume=watch.listening;watch.listening=false;
        return true;
    }
    bool active() const { return state == Running || state == Keep || state == Refresh; }
    uint32_t remaining(uint32_t now) const {
        return active() && !due(startTime,limit()) ? (limit() - uint32_t(now - startTime) + 999)/1000 : 0;
    }
    Outcome status() const {
        if (state == Sleep) return Idle;
        if (state == Fault) return Uncertain;
        if (state == Lockout) return Cooling;
        if (active()) return Active;
        return Busy;
    }
    void change(State next, uint32_t now) {
        state = next;
        entered = now;
        io.logState(next);
    }
    void finish(Outcome result) {
        if (replyDue) io.result(result);
        replyDue = false;
        request = None;
    }
    void off(State next, Outcome outcome, uint32_t now) {
        idle.verifiedWake=false;
        if (next==Fault || (next==Lockout && outcome==Failure)) reason=BusFault;
        if (next==Sleep && outcome==Failure) reason=StartFailed;
        if (outcome==Stopped && reason==NoReason) reason=StopConfirmed;
        io.power(false);
        change(next,now);
        finish(outcome);
    }
    void enable(State next, uint32_t now) {
        parser.count = 0;
        io.power(true);
        lastRx = began = now;
        init = probe = false;
        change(next,now);
    }
    void sniff(uint32_t now) {
        if (state == Sleep && !idle.busy() && !watch.listening && !watch.resume) enable(Listen,now);
    }
    void send(State next, uint32_t now) {
        uint8_t b[7] = {0x24};
        switch(next) {
        case Wake: wakeMatch=0; b[1]=4; b[2]=0x50; b[3]=0x30; b[4]=0x3a; break;
        case Starting: case Refresh:
            b[1]=5; b[2]=0x2a; b[3]=0x21; b[4]=nextMinutes; b[5]=nextTarget+50; break;
        case Keep: b[1]=4; b[2]=0x44; b[3]=0x2a; b[4]=0; break;
        case Stopping: b[1]=2; b[2]=0x10; ++attempts; break;
        default: return;
        }
        unsigned n = b[1]+2;
        for (unsigned i=0;i<n-1;++i) b[n-1] ^= b[i];
        echo = false;
        parser.count = 0;
        change(next,now);
        lastTx = now;
        if (next == Keep) lastKeep = now;
        io.write(b,n);
    }
    void stop(uint32_t now, bool failed) {
        if (state == Stopping) return;
        if (!owns()) {
            if (powered()) off(Sleep,Idle,now);
            else finish(status());
            return;
        }
        attempts = 0;
        faultStop = failed;
        change(Stopping,now);
    }
    void command(Command cmd, uint32_t now, uint8_t temp=celsius, uint8_t mins=minutes) {
        if(cmd==Stop){cancelWatch();idle.finish(now);}
        request = cmd;
        replyDue = true;
        if (cmd == Stop) { stop(now,false); return; }
        if (cmd==Adjust) {
            if (state!=Running && state!=Keep) { finish(Busy); return; }
            request=cmd=Heat;
        }
        if (cmd != Heat) { finish(status()); return; }
        if (temp<5 || temp>35 || mins<5 || mins>120) { finish(Failure); return; }
        nextTarget=temp; nextMinutes=mins;
        if (state == Sleep) {
            reason=NoReason;
            if(watch.listening && watch.expired(now))cancelWatch();
            // Transfer an uninterrupted observation only. The receiver stays on.
            if(watch.resume && !watch.expired(now) && idle.stage==IdleProbe<IO>::Silence){
                watch.quietSince=idle.began;
                idle.finish(now,false);
                watch.listening=true;
            }
            if(watch.listening){
                if(!io.lineClear()){
                    forgetWake();watch.quietSince=now;watch.resume=false;finish(Busy);return;
                }
                uint32_t observed=watch.credit(now);
                watch.clear();parser.count=0;init=probe=echo=false;
                lastRx=now;began=now-observed;
                change(Quiet,began);
            }else{
                watch.clear();idle.finish(now);enable(Quiet,now);
            }
            return;
        }
        if (state == Running || state == Keep) return;
        finish(state == Fault ? Uncertain : Busy);
    }
    void frame(const uint8_t *b, unsigned n, uint32_t now) {
        io.trace(b,n);
        if (!powered() || state==Listen) return;
        uint8_t a=b[0], op=b[2];
        if (state == Quiet) { off(Sleep,Busy,now); return; }
        if (a == 0x34 && (op==0x2a || op==0x44 || op==0x10)) {
            reason=TakenOver;
            // Another controller took over. Do not send STOP into its session.
            off(owns()?Lockout:Sleep, Busy, now);
            return;
        }
        if (state==Wake || state==Ready) {
            if(state==Wake && replyDue && request==Heat && echo && !init &&
               wakeMatch==sizeof WakeFrames::WAKE+sizeof WakeFrames::SHORT_REPLY &&
               WakeFrames::is(b,n,WakeFrames::SHORT_REPLY)){
                beginStartProbe(now);return;
            }
            if (WakeFrames::is(b,n,WakeFrames::WAKE)) echo=true;
            if (!echo) return;
            if (WakeFrames::is(b,n,WakeFrames::INIT)) init=true;
            if (init && WakeFrames::is(b,n,WakeFrames::PROBE)) probe=true;
            if (probe && WakeFrames::is(b,n,WakeFrames::ACK)) change(Ready,now);
            return;
        }
        if (state==Starting || state==Refresh) {
            if (n!=7 || b[3]!=0x21 || b[4]!=nextMinutes || b[5]!=nextTarget+50) return;
            if (a==0x24 && op==0x2a) echo=true;
            if (echo && a==0x42 && op==0xaa) {
                target=nextTarget; runtime=nextMinutes;
                lastKeep = startTime = lastTx;
                change(Running,now);
                finish(Accepted);
            }
        } else if (state==Keep) {
            if (a==0x24 && n==6 && op==0x44 && b[3]==0x2a && b[4]==0) echo=true;
            if (echo && a==0x42 && n==5 && op==0xc4 && b[3]==0) change(Running,now);
        } else if (state==Stopping && attempts) {
            if (a==0x24 && op==0x10 && n==4) echo=true;
            if (echo && a==0x42 && op==0x90 && n==4) off(Lockout,faultStop?Failure:Stopped,now);
        }
    }
    void feed(uint8_t b, uint32_t now) {
        forgetWake();
        if(watch.listening){watch.quietSince=now;return;}
        if(idle.busy()){idle.feed(b,now);return;}
        if (!powered()) return;
        if(state==CheckWake){
            if(startProbe.done){off(Sleep,Busy,now);return;}
            startProbe.feed(b,now);
            if(startProbe.done&&!startProbe.verifiedWake)
                off(Sleep,startProbe.value.millivolts?Busy:Failure,now);
            return;
        }
        if(state==Wake && wakeMatch!=0xff){
            // Do not let parser resynchronisation hide a stray byte before the short reply.
            using namespace WakeFrames;
            if(uint32_t(now-lastTx)>=shortWindowMs || (wakeMatch&&uint32_t(now-lastRx)>=150) ||
               wakeMatch>=sizeof WAKE+sizeof SHORT_REPLY ||
               b!=(wakeMatch<sizeof WAKE?WAKE[wakeMatch]:SHORT_REPLY[wakeMatch-sizeof WAKE]))
                wakeMatch=0xff;
            else ++wakeMatch;
        }
        if (due(lastRx,150)) parser.count=0;
        lastRx=now;
        if (state==Quiet) { off(Sleep,Busy,now); return; }
        parser.push(b,[&](const uint8_t *p, unsigned n) { frame(p,n,now); });
    }

    void tick(uint32_t now, bool localStop) {
        if(idle.verifiedWake && (localStop || uint32_t(now-idle.ended)>=wakeReuseMs || !io.lineClear()))
            forgetWake();
        if(watch.listening){
            if(localStop||watch.expired(now))cancelWatch();
            else if(!io.lineClear())watch.quietSince=now;
            return;
        }
        if(idle.busy())idle.tick(now,localStop);
        // Keep the original deadline until the in-flight read completes.
        if(idle.busy())return;
        if(watch.resume){
            watch.resume=false;
            if(localStop||watch.expired(now))forgetWake();
            else if(state==Sleep){
                io.power(true);watch.listening=true;watch.quietSince=now;
            }
            return;
        }
        if (localStop && state!=Listen && powered() && state!=Stopping) {
            stop(now,request==Heat);
        }
        if (active() && due(startTime,limit())) { reason=TimedOut; stop(now,request==Heat); }
        switch(state) {
        case Sleep: case Fault: break;
        case Listen: if (due(entered,60000)) off(Sleep,Idle,now); break;
        case Quiet:
            if (due(entered,busSilenceMs)) {
                if (!io.lineClear()) off(Sleep,Busy,now);
                else {
                    // Single use, checked at transmission, never on a read or a failed wake.
                    bool reuse=idle.verifiedWake && replyDue && request==Heat;
                    idle.verifiedWake=false;
                    send(reuse?Starting:Wake,now);
                }
            }
            break;
        case CheckWake:
            if(!replyDue || request!=Heat || due(began,24000)){off(Sleep,Failure,now);break;}
            if(!startProbe.done)startProbe.tick(now,false);
            if(startProbe.done){
                if(!startProbe.verifiedWake){off(Sleep,Failure,now);break;}
                if(!io.lineClear()){off(Sleep,Busy,now);break;}
                if(due(startProbe.ended,500)){
                    startProbe.verifiedWake=false;
                    send(Starting,now);
                }
            }
            break;
        case Wake: case Ready:
            if (due(began,24000)) off(Sleep,Failure,now);
            else if (state==Ready && due(lastRx,500) && io.lineClear()) send(Starting,now);
            break;
        case Starting: case Keep: case Refresh:
            if (due(entered,1600)) stop(now,true);
            break;
        case Running:
            if (due(lastKeep,17500)) stop(now,true);
            else if (due(lastRx,120) && io.lineClear()) {
                if (request==Heat) send(Refresh,now);
                else if (due(lastKeep,15000)) send(Keep,now);
            }
            break;
        case Stopping:
            if (due(entered,2000) && (!io.lineClear() || !due(lastRx,80))) off(Fault,Uncertain,now);
            else if ((!attempts || due(entered,1400)) && due(lastTx,100) && due(lastRx,80) && io.lineClear()) {
                if (attempts>=3) off(Fault,Uncertain,now);
                else send(Stopping,now);
            }
            break;
        case Lockout: if (due(entered,300000)) { reason=NoReason; change(Sleep,now); } break;
        }
    }
    bool measure(OneShot &q,uint32_t now,uint8_t type=Sample) {
        if (state!=Running || replyDue || !due(lastRx,150) || due(lastKeep,12000) ||
            remaining(now)<=3 || !io.lineClear() || !q.begin(now,type)) return false;
        uint8_t msg[5];q.request(msg);
        lastTx=now;
        parser.count=0;
        io.write(msg,sizeof(msg));
        return true;
    }
};
} // namespace webasto
