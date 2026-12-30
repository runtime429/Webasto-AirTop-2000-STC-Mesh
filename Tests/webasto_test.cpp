#include "WebastoTelemetry.h"
#include "W447Gate.h"
using namespace webasto;
struct Pins {
    uint32_t seq=0;
    void recessive(){seq=seq*10+1;}
    void enable(bool v){seq=seq*10+(v?2:4);}
    void settle(){seq=seq*10+3;}
    void releaseTx(){seq=seq*10+5;}
};
static uint32_t now;
bool Throttle::isWithinTimespanMs(uint32_t from,uint32_t d){return uint32_t(now-from)<d;}
#define CHECK(x) do { if(!(x)) return __LINE__; } while(0)
struct Bus {
    bool powerOn=false,clear=true;
    uint8_t tx[7]{};
    unsigned n=0,writes=0;
    Outcome resultCode=Pending;
    void power(bool v){powerOn=v;}
    bool lineClear(){return clear;}
    void write(const uint8_t *b,unsigned size){memcpy(tx,b,size);n=size;writes++;}
    void logState(State){}
    void result(Outcome r){resultCode=r;}
    void trace(const uint8_t*,unsigned){}
};
struct Rig {
    Bus b{};
    Controller<Bus> c{b};
    void tick(uint32_t d,bool local=false){now+=d;c.tick(now,local);}
    void feed(const uint8_t *p,unsigned n){for(unsigned i=0;i<n;++i)c.feed(p[i],now);}
    template<unsigned N> void rx(const uint8_t (&a)[N]){feed(a,N);}
    void echo(){feed(b.tx,b.n);}
    void wake(unsigned silence=500){
        c.command(Heat,now);
        tick(17000);
        echo();
        tick(700);
        rx({0,0x33,5,0xd0,0x3a,3,0xf5,0x2a});
        tick(800);
        rx({0x34,4,0x50,0x30,0x3a,0x6a,0x43,4,0x7f,0x50,0x11,0x79});
        tick(silence);
    }
    void heatAck(){echo();rx({0x42,5,0xaa,0x21,40,74,0xae});}
    void stopAck(){echo();rx({0x42,2,0x90,0xd0});}
};
extern "C" int tests(unsigned id){
    now=0xffffd000U;
    Rig r;
    auto &c=r.c;
    auto &b=r.b;
    switch(id){
    case 1: {
        r.wake();
        const uint8_t tx[]={0x24,5,0x2a,0x21,40,74,0x48};
        CHECK(c.state==Starting && b.n==7 && !memcmp(tx,b.tx,7));
        r.heatAck();
        CHECK(c.state==Running && b.resultCode==Accepted && c.remaining(now)==2400);
        for(int i=1;i<160;i++) {
            r.tick(15000);
            CHECK(c.state==Keep && b.tx[5]==0x4e);
            r.echo();
            r.rx({0x42,3,0xc4,0,0x85});
            CHECK(c.state==Running);
        }
        r.tick(14999);
        CHECK(c.remaining(now)==1);
        r.tick(1);
        r.tick(15);
        CHECK(c.state==Stopping && b.writes==162 && b.tx[2]==0x10 && b.tx[3]==0x36);
        r.stopAck();
        CHECK(!b.powerOn && c.state==Lockout);
        r.tick(300000);
        CHECK(c.state==Sleep);
        break;
    }
    case 2:
        r.wake();r.heatAck();r.tick(10000);c.command(Heat,now);r.tick(1);
        CHECK(c.state==Refresh && c.remaining(now)==2390);
        r.heatAck();
        CHECK(c.remaining(now)==2400 && b.writes==3);
        break;
    case 3:
        c.command(Heat,now); r.tick(16999); CHECK(!b.writes);
        r.rx({0x34,2,0x10,0x26});CHECK(!b.powerOn && !b.writes && b.resultCode==Busy);break;
    case 4:
        r.wake();r.echo();r.rx({0x42,5,0xaa,0x21,40,74,0xaf});
        CHECK(c.state==Starting);r.tick(1600);r.tick(20);r.stopAck();
        CHECK(b.resultCode==Failure && !b.powerOn);break;
    case 5:
        r.wake();r.heatAck();r.tick(15000);r.tick(1600);r.tick(20);
        CHECK(c.state==Stopping);
        r.tick(1400);r.tick(1400);r.tick(1400);
        CHECK(c.state==Fault && c.status()==Uncertain && !b.powerOn && b.writes==6);
        c.command(Heat,now);CHECK(c.state==Fault && !b.powerOn);break;
    case 6:
        r.wake();r.heatAck();r.tick(500,true);r.stopAck();CHECK(!b.powerOn && c.state==Lockout);break;
    case 7:
        c.sniff(now);r.rx({0x34,2,0x10,0x26});r.tick(60000);CHECK(!b.powerOn && !b.writes);break;
    case 8:
        c.command(Heat,now);r.tick(17000);r.echo();r.tick(7000);
        CHECK(c.state==Sleep && b.writes==1 && b.resultCode==Failure);break;
    case 9:
        r.wake();r.heatAck();r.tick(1000);c.command(Stop,now);r.tick(15);r.stopAck();
        CHECK(b.resultCode==Stopped && c.state==Lockout && !b.powerOn);break;
    case 10:
        r.wake();r.heatAck();r.rx({0x34,2,0x10,0x26});
        CHECK(!b.powerOn && b.writes==2 && c.state==Lockout);break;
    case 11:{
        Gate g;Frame f;f.command=Heat;f.phase=Confirm;f.transaction=42;f.token[0]=1;
        CHECK(f.valid());g.pending=f;g.live=true;g.issued=now;
        f.token[1]=5;CHECK(!g.consume(f));f.token[1]=0;
        CHECK(g.consume(f));CHECK(!g.consume(f));g.live=true;now+=18000;CHECK(!g.consume(f));
        f.duration=41;CHECK(!f.valid());break;
    }
    case 12:{
        Button key;
        auto press=[&](bool v,int ms){now+=ms;return key.poll(v,now);};
        CHECK(press(true,0)==None);CHECK(press(true,3000)==None);
        press(false,0);press(false,100);press(true,50);press(true,40);
        CHECK(press(true,1959)==None);CHECK(press(true,1)==Heat);CHECK(press(true,10000)==None);
        press(false,1);CHECK(press(false,40)==None);CHECK(press(false,600)==None);break;
    }
    case 13:{
        Button key;
        auto press=[&](bool v,int ms){now+=ms;return key.poll(v,now);};
        press(false,100);auto tap=[&](){press(true,80);press(true,60);press(false,20);return press(false,40);};
        CHECK(tap()==None);CHECK(press(false,451)==Status);
        CHECK(tap()==None);CHECK(tap()==Stop);CHECK(press(false,500)==None);break;
    }
    case 14:
        c.command(Heat,now);r.tick(12000);c.command(Stop,now);r.tick(15000);CHECK(!b.writes && !b.powerOn);break;
    case 15:
        r.wake();r.rx({0x42,5,0xaa,0x21,40,74,0xae});CHECK(c.state==Starting);break;
    case 16:
        c.command(Heat,now);b.clear=false;r.tick(17000);CHECK(!b.powerOn && !b.writes && b.resultCode==Busy);break;
    case 17:{
        Pins pins;linSleep(pins,false);CHECK(pins.seq==435);break;
    }
    case 18:{
        Pins pins;linSleep(pins,true);CHECK(pins.seq==123435);break;
    }
    case 19:
        for(unsigned i=0;i<86400;++i){ r.tick(1000);CHECK(!b.powerOn && !b.writes && c.state==Sleep); }
        break;
    case 20:
        c.command(Status,now);CHECK(!b.powerOn && !b.writes && b.resultCode==Idle);
        c.command(Stop,now);CHECK(!b.powerOn && !b.writes && b.resultCode==Idle);break;
    case 21:
        c.command(Heat,now); r.tick(17000);r.echo();r.tick(450);
        CHECK(c.state==Wake && b.writes==1 && b.tx[2]==0x50);
        r.rx({0x34,4,0x44,0x2a,0,0x5e});r.tick(8000);
        CHECK(c.state==Sleep && !b.powerOn && b.resultCode==Busy && b.writes==1);
        break;
    case 22:
        r.wake(499);
        CHECK(c.state==Ready && b.writes==1 && b.tx[2]==0x50);
        r.rx({0x34,5,0x2a,0x21,0xff,0x49,0x8c});r.tick(8000);
        CHECK(c.state==Sleep && !b.powerOn && b.resultCode==Busy && b.writes==1);
        break;
    case 23: {
        Frame f; f.command=Heat;f.version=2;f.phase=Confirm;f.transaction=7;
        f.temperature=35;f.duration=120;CHECK(f.valid());
        Gate g;g.pending=f;g.live=true;g.issued=now;
        f.duration=119;CHECK(!g.consume(f));f.duration=120;f.temperature=34;CHECK(!g.consume(f));
        f.temperature=35;CHECK(g.consume(f)&&!g.consume(f));
        f.duration=121;CHECK(!f.valid());f.duration=4;CHECK(!f.valid());
        f.duration=5;f.temperature=5;CHECK(f.valid());f.temperature=36;CHECK(!f.valid());break;
    }
    case 24:
        c.command(Adjust,now,35,120);CHECK(c.state==Sleep && !b.powerOn && !b.writes && b.resultCode==Busy);
        r.wake();r.heatAck();c.command(Adjust,now,35,120);r.tick(150);
        CHECK(c.state==Refresh && b.tx[4]==120 && b.tx[5]==85 && c.runtime==40);
        r.heatAck();CHECK(c.state==Refresh);
        r.rx({0x42,5,0xaa,0x21,120,85,0xe1});CHECK(c.state==Running && c.remaining(now)==7200);
        break;
    case 25:{
        OneShot q;CHECK(!c.measure(q,now) && !b.powerOn && !b.writes);
        r.wake();r.heatAck();r.tick(200);
        CHECK(c.measure(q,now)&&b.tx[4]==0x72&&!c.measure(q,now));
        r.tick(850);CHECK(c.state==Running);r.tick(13950);CHECK(c.state==Keep && b.writes==4);break;
    }
    case 26:{
        OneShot q;Reading val;
        const uint8_t sample[]={0x42,11,0xd0,5,71,0x2e,0xe0,1,0,0,0,0,0};
        const uint8_t echo[]={0x24,3,0x50,5,0x72};
        q.begin(now);CHECK(!q.parse(sample,13,val));q.parse(echo,5,val);
        CHECK(!q.parse(sample,12,val));CHECK(q.parse(sample,13,val)&&val.tempPlus50==71&&val.millivolts==12000&&val.flame==1);
        CHECK(!q.parse(sample,13,val));q.begin(now);q.parse(echo,5,val);now+=850;
        CHECK(!q.parse(sample,13,val));break;
    }
    case 27:{
        OneShot q;r.wake();r.heatAck();r.tick(12001);
        CHECK(!c.measure(q,now)&&b.writes==2);r.tick(2999);CHECK(c.state==Keep&&!c.measure(q,now));
        r.rx({0x34,2,0x10,0x26});CHECK(c.reason==TakenOver&&c.state==Lockout&&!b.powerOn&&!c.measure(q,now));break;
    }
    case 28:{
        OneShot q;r.wake();r.heatAck();r.tick(250);CHECK(c.measure(q,now));r.tick(200,true);
        CHECK(c.state==Stopping&&b.tx[2]==0x10);r.stopAck();CHECK(c.reason==StopConfirmed);break;
    }
    case 29:{
        w447::Enrollment e;
        CHECK(!e.start(now,true,true));e.arm(now);CHECK(!e.start(now,false,true));
        CHECK(!e.start(now,true,true));e.arm(now);CHECK(!e.start(now,true,false));
        CHECK(e.start(now,true,true));CHECK(!e.start(now,true,true));
        CHECK(e.finish(now,true,true,true));CHECK(!e.finish(now,true,true,true));break;
    }
    case 30:{
        w447::Enrollment e;
        e.arm(now);CHECK(e.start(now,true,true));CHECK(!e.finish(now,false,true,true));
        e.arm(now);CHECK(e.start(now,true,true));CHECK(!e.finish(now,true,false,true));
        e.arm(now);CHECK(e.start(now,true,true));CHECK(!e.finish(now,true,true,false));
        e.arm(now);CHECK(e.start(now,true,true));e.cancel();CHECK(!e.finish(now,true,true,true));break;
    }
    case 31:{
        w447::Enrollment e;e.arm(now);e.keep(now+6000,true);CHECK(!e.start(now+6001,true,true));
        e.arm(now);for(unsigned n=1;n<45;n++)e.keep(now+n*2000,true);
        CHECK(e.live(now+89999,true));CHECK(!e.live(now+90000,true));break;
    }
    case 32:{
        Frame f;f.command=Info;f.transaction=42;CHECK(!f.valid());f.version=2;CHECK(f.valid());
        f.temperature++;CHECK(!f.valid());f.temperature--;f.command=7;CHECK(!f.valid());
        c.command(Info,now);CHECK(!b.powerOn&&!b.writes&&c.status()==Idle);break;
    }
    case 33: case 34: case 35: case 36: case 37: case 38: case 39: case 40: case 41: case 42: case 43: case 44:{
        CHECK(c.readIdle(now));CHECK(!c.readIdle(now)&&b.powerOn&&!b.writes&&!c.active()&&c.status()==Idle);
        if(id==34)r.rx({0x34});
        if(id==35)b.clear=false;
        if(id==36)r.tick(100,true);
        if(id==37)c.command(Stop,now);
        r.tick(16999);CHECK(!b.writes);r.tick(1);
        if(id>=34&&id<=37){CHECK(!b.powerOn&&!b.writes&&c.idle.done);break;}
        const uint8_t wake[]={0x24,4,0x50,0x30,0x3a,0x7a};
        CHECK(b.n==6&&b.writes==1&&!memcmp(b.tx,wake,6));
        if(id==38){r.tick(7000);CHECK(!b.powerOn&&b.writes==1);break;}
        r.echo();r.tick(690);r.rx({0,0x33,5,0xd0,0x3a,3,0xf5,0x2a});
        r.tick(790);r.rx({0x34,4,0x50,0x30,0x3a,0x6a,0x43,4,0x7f,0x50,0x11,0x79});
        r.tick(499);CHECK(b.writes==1);
        if(id==39)r.rx({0x34,4,0x44,0x2a,0,0x5e});
        if(id==40)r.tick(1,true);
        r.tick(1);
        if(id==39||id==40){CHECK(!b.powerOn&&b.writes==1&&c.idle.done);break;}
        const uint8_t data[]={0x24,3,0x50,5,0x72};
        CHECK(b.n==5&&b.writes==2&&!memcmp(b.tx,data,5));
        if(id!=41)r.echo();
        if(id==42)r.tick(850);
        if(id==43)r.rx({0x42,11,0xd0,5,58,0x30,0x16,1,0,0,0,0,0x80});
        else r.rx({0x42,11,0xd0,5,58,0x30,0x16,1,0,0,0,0,0x81});
        r.tick(1000);
        CHECK(!b.powerOn&&!c.powered()&&!c.idle.verifiedWake&&b.writes==2&&c.idle.done&&c.status()==Idle);
        CHECK(c.idle.value.millivolts==((id==33||id==44)?12310:0));
        c.idle.done=false;CHECK(!c.readIdle(now));r.tick(20000);
        if(id==44){CHECK(c.readIdle(now));c.command(Heat,now);CHECK(c.state==Quiet&&!c.idle.busy());r.tick(16000);CHECK(b.writes==2);}
        else {r.tick(24000);CHECK(!b.powerOn&&!c.powered()&&b.writes==2);}
        break;
    }
    case 45: case 46: case 47: case 48: case 49: {
        ReadWindow w{};
        Frame f{};f.transaction=123;f.command=Sample;f.version=2;
        CHECK(!w.take(f)); // v2 legacy
        f.token[0]='R';f.token[1]='5';f.token[2]=1;
        if(id==45){
            CHECK(w.take(f));CHECK(!w.take(f));
            f.token[2]=0;CHECK(!w.take(f));
            for(unsigned i=1;i<=31;i++){f.transaction=i;CHECK(w.take(f));}
            f.transaction=123;CHECK(!w.take(f));
            f.transaction=200;CHECK(w.take(f));CHECK(!w.take(f));
        }else if(id==46){
            for(int i=1;i<=255;i++){
                f.command=i;
                CHECK(directRead(f)==(i==Sample||i==Info||i==Status));
            }
        }else if(id==47){
            f.phase=Confirm;CHECK(!w.take(f));f.phase=Result;CHECK(!w.take(f));
            f.phase=Open;f.version=1;f.command=Status;CHECK(!w.take(f));
            f.version=2;f.token[2]=2;CHECK(!w.take(f));f.token[2]=1;
            f.remaining=1;CHECK(!w.take(f));f.remaining=0;
            f.duration=41;CHECK(!w.take(f));f.duration=40;
            f.transaction=0;CHECK(!w.take(f));f.transaction=123;CHECK(w.take(f));
        }else if(id==48){
            Gate control{};control.pending.command=Heat;control.pending.transaction=77;
            control.live=true;control.issued=now;
            CHECK(w.take(f));CHECK(control.valid());CHECK(!control.consume(f));
            Frame confirm=control.pending;confirm.phase=Confirm;
            CHECK(control.consume(confirm));CHECK(!control.consume(confirm));
        }else{
            f.token[2]=0;f.command=Status;CHECK(w.take(f));
            f.command=Info;f.transaction++;CHECK(w.take(f));
            f.command=Sample;f.transaction++;CHECK(w.take(f));
            CHECK(!w.take(f));CHECK(!b.powerOn&&b.writes==0);
        }
        break;
    }
    case 50:{
        StartupNotice boot;boot.initializedAt=now;StartupWindow seen;
        Frame f{};CHECK(!boot.make(now+999,42,f));CHECK(!boot.make(now+1000,0,f));
        CHECK(boot.make(now+1000,42,f)&&f.valid()&&f.command==ListenOnBoot);
        CHECK(!boot.make(now+2000,43,f)&&seen.take(f)&&!seen.take(f));
        CHECK(!directRead(f));f.version=2;CHECK(!f.valid());f.version=3;
        f.phase=Confirm;CHECK(!f.valid());f.phase=Open;
        f.token[1]=1;CHECK(!f.valid());f.token[1]=0;
        for(unsigned op=0;op<256;op++){f.command=op;CHECK(f.valid()==(op==ListenOnBoot));}
        break;
    }
    case 51: case 52: case 53: case 54: case 55: case 56: case 57: case 58:
    case 59: case 60: case 61: case 62: case 63: case 64: case 65: case 66: {
        c.listenOnBoot(now);CHECK(c.watch.listening&&b.powerOn&&c.status()==Idle&&!c.replyDue&&!b.writes);
        uint32_t opened=now;
        if(id==51){
            r.tick(16999);CHECK(c.watch.credit(now)==16999);r.tick(1);
            CHECK(c.watch.credit(now)==17000&&!b.writes);
            r.tick(1182999);CHECK(b.powerOn&&!b.writes);c.listenOnBoot(now);r.tick(1);
            CHECK(!c.powered()&&!b.powerOn&&!b.writes&&c.status()==Idle);break;
        }
        if(id==52){
            for(unsigned i=0;i<80;i++){r.tick(14999);r.rx({0x34,4,0x44,0x2a,0,0x5e});r.tick(1);}
            CHECK(!b.writes&&!b.powerOn&&!c.powered()&&now-opened==1200000);break;
        }
        if(id==53){
            r.tick(24000);r.rx({0x34});r.tick(4000);
            CHECK(c.watch.credit(now)==4000);c.command(Heat,now);
            r.tick(12999);CHECK(!b.writes);r.tick(1);CHECK(c.state==Wake&&b.writes==1);break;
        }
        if(id==54){
            r.tick(30000);c.command(Heat,now);CHECK(!b.writes);
            r.tick(0);CHECK(c.state==Wake&&b.writes==1&&b.tx[2]==0x50);break;
        }
        if(id==55){
            r.tick(6000);CHECK(c.readIdle(now));r.tick(10999);CHECK(!b.writes);
            r.tick(1);CHECK(b.writes==1&&b.tx[2]==0x50);r.tick(7000);
            CHECK(c.watch.listening&&c.watch.opened==opened&&c.watch.credit(now)==0);
            r.tick(1176000);CHECK(!b.powerOn&&b.writes==1);break;
        }
        if(id==56){
            r.tick(17000);b.clear=false;r.tick(1);CHECK(!c.watch.credit(now));
            c.command(Heat,now);CHECK(b.resultCode==Busy&&!b.writes);
            b.clear=true;r.tick(16999);CHECK(c.watch.credit(now)==16999&&!b.writes);break;
        }
        if(id==57){r.tick(5000,true);CHECK(!b.powerOn&&!c.powered()&&!b.writes);break;}
        if(id==58){r.tick(20000);c.command(Stop,now);CHECK(!c.powered()&&!b.writes&&!b.powerOn);break;}
        if(id==59){
            r.tick(1199999);now++;c.command(Heat,now);r.tick(16999);
            CHECK(!b.writes);r.tick(1);CHECK(b.writes==1);break;
        }
        if(id==60){
            r.tick(22000);c.command(Heat,now);r.rx({0x34});r.tick(1);
            CHECK(!b.writes&&c.state==Sleep&&b.resultCode==Busy);break;
        }
        if(id==61){
            r.tick(4000);CHECK(c.readIdle(now));r.tick(6000);c.command(Heat,now);
            CHECK(!c.idle.busy()&&c.idle.done);r.tick(6999);CHECK(!b.writes);r.tick(1);
            CHECK(b.writes==1&&c.state==Wake);break;
        }
        if(id==62){
            r.tick(1199999);CHECK(c.readIdle(now));r.tick(0);CHECK(b.writes==1);
            r.tick(7000);CHECK(!c.watch.listening&&!b.powerOn&&b.writes==1);break;
        }
        if(id==63){
            r.tick(1199999);c.command(Heat,now);r.tick(0);r.echo();r.tick(700);
            r.rx({0,0x33,5,0xd0,0x3a,3,0xf5,0x2a,0x34,4,0x50,0x30,0x3a,0x6a,0x43,4,0x7f,0x50,0x11,0x79});
            r.tick(500);r.heatAck();CHECK(c.active());c.listenOnBoot(now);
            CHECK(c.active()&&!c.watch.listening&&b.writes==2);break;
        }
        if(id==64){
            r.tick(23000);CHECK(c.readIdle(now));r.tick(0);
            r.echo();r.rx({0x33,5,0xd0,0x3a,3,0xf5,0x2a,0x34,4,0x50,0x30,0x3a,0x6a,0x43,4,0x7f,0x50,0x11,0x79});
            r.tick(500);r.echo();r.rx({0x42,11,0xd0,5,58,0x30,0x16,1,0,0,0,0,0x81});r.tick(1);
            CHECK(c.watch.listening&&b.writes==2&&c.idle.value.millivolts==12310);
            c.command(Heat,now);r.tick(16999);CHECK(b.writes==2);r.tick(1);CHECK(b.writes==3);break;
        }
        if(id==65){
            r.tick(42000);CHECK(c.readIdle(now));r.rx({0x34});r.tick(1);CHECK(!b.writes);
            CHECK(c.watch.listening&&c.watch.credit(now)==0);break;
        }
        r.tick(1199999);r.rx({0x34});r.tick(1);CHECK(!b.powerOn&&!b.writes);
        CHECK(c.readIdle(now));r.tick(16999);CHECK(!b.writes);r.tick(1);CHECK(b.writes==1);break;
    }
    case 67: case 68: case 69: case 70: case 71: case 72: case 73: case 74:
    case 75: case 76: case 77: case 78: case 79: case 80: case 81: case 82: case 83: case 84: {
        if(id==68)c.command(Heat,now);
        else {
            if(id==69){c.listenOnBoot(now);r.tick(19000);}
            CHECK(c.readIdle(now));
        }
        auto failed=[&](ReadError err){
            return c.idle.done && !c.idle.busy() && c.state==Sleep &&
                c.idle.value.millivolts==0 && c.idle.value.tempPlus50==255 &&
                c.idle.value.flame==uint8_t(err) && !b.powerOn;
        };
        if(id==70){r.rx({0x34});CHECK(failed(ReadError::Traffic)&&!b.writes);break;}
        if(id==71){b.clear=false;r.tick(17000);CHECK(failed(ReadError::LineLow)&&!b.writes);break;}
        r.tick(id==69?0:17000);
        CHECK(b.writes==1 && b.tx[2]==0x50 && b.tx[3]==0x30);
        if(id==72){r.tick(7000);CHECK(failed(ReadError::NoEcho));break;}
        r.tick(48);r.echo();r.tick(660);r.rx({0});
        if(id==73){r.tick(6300);CHECK(failed(ReadError::NoInit));break;}
        const uint8_t init[]={0x33,5,0xd0,0x3a,3,0xf5,0x2a};
        r.tick(80);r.rx(init);
        if(id==74){
            for(int i=0;i<16;i++){r.tick(380);r.rx(init);}
            r.tick(132);CHECK(failed(ReadError::NoProbe)&&b.writes==1);break;
        }
        r.tick(383);
        if(id==75){r.rx({0x33,5,0xd0,0x3a,3,0xf5,0x2b});CHECK(failed(ReadError::Sequence)&&b.writes==1);
            CHECK(c.idle.deviation[0]==3&&c.idle.deviation[1]==6&&c.idle.deviation[2]==0x2a&&c.idle.deviation[3]==0x2b);break;}
        if(id==76){r.rx({0x33,5});r.tick(150);CHECK(failed(ReadError::Partial)&&b.writes==1);break;}
        r.rx(init);
        if(id==77){r.rx({0x34,4,0x44,0x2a,0,0x5e});CHECK(failed(ReadError::Sequence)&&b.writes==1);break;}
        r.tick(384);r.rx(init);r.tick(32);r.rx({0x34,4,0x50,0x30,0x3a,0x6a});
        if(id==78){r.tick(6000);CHECK(failed(ReadError::NoAck)&&b.writes==1);break;}
        if(id==79){r.rx(init);CHECK(failed(ReadError::Sequence)&&b.writes==1);break;}
        r.tick(32);r.rx({0x43,4,0x7f,0x50,0x11,0x79});
        r.tick(499);CHECK(b.writes==1);r.tick(1);
        CHECK(b.writes==2);
        if(id==68){CHECK(b.tx[2]==0x2a);r.heatAck();CHECK(c.active());break;}
        CHECK(b.tx[2]==0x50&&b.tx[3]==5&&b.n==5);
        if(id==80){r.tick(850);CHECK(failed(ReadError::NoSensorEcho));break;}
        r.tick(24);r.echo();
        if(id==81){r.tick(826);CHECK(failed(ReadError::NoSensor));break;}
        if(id==82){r.rx({0x42,11,0xd0,5,58,49,56,0,0,0,0,0,0xae});CHECK(failed(ReadError::BadSensor));break;}
        if(id==83){r.tick(15,true);CHECK(failed(ReadError::Interrupted));break;}
        if(id==84){r.rx({0x42,11,0xd0,5,58,0,0,0,0,0,0,0,0x2e});CHECK(failed(ReadError::BadSensor));break;}
        r.tick(62);r.rx({0x42,11,0xd0,5,58,49,56,0,0,0,0,0,0xaf});
        r.tick(1);
        CHECK(c.idle.done&&c.idle.value.tempPlus50==58&&c.idle.value.millivolts==12600);
        CHECK(!c.active()&&b.writes==2&&b.powerOn&&c.idle.verifiedWake);
        CHECK(c.watch.listening==(id==69));
        c.idle.done=false;r.tick(19998);CHECK(c.idle.coolingDown()&&!c.readIdle(now));
        r.tick(1);CHECK(!c.idle.coolingDown()&&c.readIdle(now));break;
    }
    case 85:case 86:case 87:case 88:case 89:case 90:case 91:case 92:{
        bool hours=id==85||id==88;
        CHECK(c.readIdle(now,hours?Hours:Errors));
        if(id==90){r.rx({0x34,2,0x10,0x26});CHECK(!b.writes&&!c.powered());break;}
        r.tick(17000);r.echo();r.tick(20);r.rx(WakeFrames::INIT);r.rx(WakeFrames::PROBE);r.rx(WakeFrames::ACK);
        r.tick(500);CHECK(b.n==5&&b.writes==2&&b.tx[2]==(hours?0x50:0x56)&&b.tx[3]==(hours?6:1));
        r.echo();
        uint8_t h[]={0x42,11,0xd0,6,1,0,9,2,1,55,0,12,0};
        uint8_t f[]={0x42,8,0xd6,1,2,0x84,0,0xfe,3,0};
        uint8_t empty[]={0x42,4,0xd6,1,0,0};
        if(id==88)h[9]=60;
        if(id==89)f[4]=3;
        uint8_t *d=hours?h:id==87?empty:f;
        unsigned n=d[1]+2;
        for(unsigned i=0;i<n-1;i++)d[n-1]^=d[i];
        if(id==91)d[n-1]^=1;
        if(id!=92)r.feed(d,n);else r.tick(851);
        CHECK(c.idle.done&&!c.active()&&b.powerOn==(id<=87)&&b.writes==2);
        if(id<=87)CHECK(c.idle.sample.length==n-5&&!memcmp(c.idle.sample.data,d+4,n-5));
        if(id>=88)CHECK(c.idle.sample.length==0);
        break;
    }
    case 93:case 94:{
        r.wake();r.heatAck();r.tick(300);
        OneShot diag;CHECK(c.measure(diag,now,id==93?Hours:Errors));
        CHECK(b.tx[2]==(id==93?0x50:0x56)&&b.tx[3]==(id==93?6:1));
        r.echo();r.tick(14700);CHECK(c.state==Keep&&b.tx[2]==0x44);
        break;
    }
    case 95:{
        Frame req;req.command=Hours;req.version=2;req.transaction=5;
        req.token[0]='R';req.token[1]='5';
        CHECK(!req.valid());req.version=4;CHECK(directRead(req));
        req.command=Errors;CHECK(directRead(req));req.command=Update;CHECK(!req.valid());
        req.command=DirectOn;CHECK(!req.valid());req.version=2;CHECK(req.valid());
        break;
    }
    case 96:{
        Frame req;req.command=RecordOn;req.version=2;req.transaction=5;
        CHECK(req.radioInput()&&!directRead(req));
        req.version=4;CHECK(!req.valid()&&!req.radioInput());
        req.version=1;CHECK(!req.valid());req.version=2;
        req.phase=Challenge;req.token[0]=42;
        Gate log;log.pending=req;log.live=true;log.issued=now;
        req.phase=Confirm;CHECK(!req.radioInput());
        req.remaining=4102444800u;CHECK(!req.radioInput());
        req.remaining=1797711111u;CHECK(req.radioInput());
        req.token[1]=7;CHECK(!log.consume(req));req.token[1]=0;
        CHECK(log.consume(req)&&!log.consume(req));
        req.command=RecordOff;CHECK(!req.radioInput());req.remaining=0;CHECK(req.radioInput());
        req.command=Heat;req.remaining=1797711111u;CHECK(!req.radioInput());
        req.remaining=0;req.command=Hours;CHECK(!req.radioInput());
        req.command=Status;req.phase=Open;req.token[0]='R';req.token[1]='5';
        CHECK(!req.wantsRecorderStatus());memcpy(req.token+3,"R13",3);
        CHECK(req.wantsRecorderStatus()&&directRead(req));
        req.version=4;CHECK(!req.wantsRecorderStatus());
        CHECK(!b.writes&&!b.powerOn);
        break;
    }
    case 97:case 98:case 99:case 100:case 101:case 102:case 103:case 104:case 105:
    case 106:case 107:case 108:case 109:case 110:case 111:case 112:case 113:case 114:{
        // Protocol-only fixtures from the MultiControl and external-controller traces.
        const uint8_t heat10[]={0x24,5,0x2a,0x21,10,74,0x6a};
        const uint8_t reply10[]={0x42,5,0xaa,0x21,10,74,0x8c};
        const uint8_t panel[]={0x34,5,0x2a,0x21,0xff,74,0x8f};
        if(id==97||id==98){
            c.command(Heat,now,24,10);r.tick(17000);r.echo();
            r.tick(789);r.rx({0});r.rx(WakeFrames::INIT);r.tick(383);r.rx(WakeFrames::INIT);
            r.tick(384);r.rx(WakeFrames::INIT);r.tick(31);r.rx(WakeFrames::PROBE);
            r.tick(32);r.rx(WakeFrames::ACK);CHECK(c.state==Ready);
            if(id==97){
                r.rx(panel);r.rx({0x43,5,0xaa,0x21,0xff,74,0x78});
                r.tick(15000);CHECK(b.resultCode==Busy&&c.reason==TakenOver&&b.writes==1);break;
            }
            r.tick(499);CHECK(b.writes==1);r.tick(33);
        }else{
            if(id==107)now=0xffffa000u;
            if(id==104||id==105||id==113){c.listenOnBoot(now);r.tick(id==113?1199000:20000);}
            CHECK(c.readIdle(now));r.tick(c.watch.resume?0:17000);CHECK(b.writes==1);
            // Measured heater reply in the failed R13 attempts must not authorize a start.
            r.tick(15);r.echo();
            if(id==106){
                r.rx({0x42,4,0x7f,0x50,0x11,0x78});CHECK(!c.idle.verifiedWake);
                c.command(Heat,now);r.tick(17000);CHECK(c.state==Wake&&b.writes==2);break;
            }
            // Captured R13 successful read. Times are relative to its first W-Bus TX.
            r.tick(750);r.rx(WakeFrames::INIT);r.tick(390);r.rx(WakeFrames::INIT);
            r.tick(375);r.rx(WakeFrames::INIT);r.rx(WakeFrames::PROBE);r.rx(WakeFrames::ACK);
            r.tick(600);CHECK(b.writes==2&&b.tx[3]==5);r.tick(15);r.echo();
            r.rx({0x42,11,0xd0,5,0x3c,0x30,0xde,0,0,0,0,0,0x4e});
            CHECK(c.idle.done&&c.idle.value.millivolts==12510&&c.idle.verifiedWake);
            c.idle.done=false;c.idle.value=Reading{};c.idle.sample=OneShot{};r.tick(0);
            if(id==113){CHECK(!b.powerOn&&!c.idle.verifiedWake);break;}
            if(id==114){r.tick(45000);CHECK(!b.powerOn&&!c.powered()&&b.writes==2);break;}
            if(id==101)r.rx(panel);
            if(id==102)c.command(Stop,now);
            if(id==103)r.tick(1,true);
            if(id==105)r.rx({0x34});
            if(id==109){b.clear=false;r.tick(1);b.clear=true;}
            if(id==111){
                r.tick(20000);CHECK(c.readIdle(now));r.tick(17000);
                CHECK(!c.idle.verifiedWake&&b.tx[2]==0x50&&b.writes==3);break;
            }
            if(id==100)r.tick(28000);
            if(id==107)r.tick(27999);
            if(id==99)r.tick(19132); // 36.132 s from sensor reply to next TX
            if(id==104)r.tick(17000);
            c.command(Heat,now,24,10);
            if(id==104){r.tick(0);}
            else{
                r.tick(16999);CHECK(c.state==Quiet&&b.writes==2);
                if(id==108){r.rx(panel);r.tick(1);CHECK(b.resultCode==Busy&&b.writes==2);break;}
                if(id==110){b.clear=false;r.tick(1);CHECK(b.resultCode==Busy&&b.writes==2);break;}
                r.tick(1);
            }
            if((id>=100&&id<=103)||id==105||id==109){
                CHECK(c.state==Wake&&b.writes==3&&b.tx[2]==0x50);break;
            }
            CHECK(b.writes==3&&!c.idle.verifiedWake);
        }
        CHECK(c.state==Starting&&b.n==7&&!memcmp(b.tx,heat10,7)&&!c.active());
        if(id==112){
            r.rx(reply10);CHECK(!c.active());r.tick(1600);
            CHECK(c.state==Stopping&&b.writes==3);break;
        }
        r.echo();r.tick(76);r.rx(reply10);CHECK(c.active()&&b.resultCode==Accepted);
        r.tick(14924);const uint8_t keep[]={0x24,4,0x44,0x2a,0,0x4e};
        CHECK(c.state==Keep&&b.n==6&&!memcmp(b.tx,keep,6));
        r.echo();r.rx({0x42,3,0xc4,0,0x85});CHECK(c.state==Running);break;
    }
    case 115:case 116:case 117:case 118:case 119:case 120:case 121:case 122:
    case 123:case 124:case 125:case 126:case 127:case 128:case 129:case 130:
    case 131:case 132:case 133:case 134:case 135:case 136:case 137:case 138:{
        bool reading=id==116||id==130||id==138;
        if(id==132)now=0xffffbd00u;
        if(reading)CHECK(c.readIdle(now));else c.command(Heat,now,24,id==133?20:40);
        r.tick(16999);CHECK(!b.writes);r.tick(1);
        CHECK(b.writes==1&&b.n==6&&b.tx[2]==0x50&&b.tx[3]==0x30);
        r.tick(15);
        if(id==134)r.rx({0xff});
        if(id!=117)r.echo();
        if(id==118)r.rx({0x42,4,0x7f,0x50,0x11,0x79});
        else if(id==119)r.rx({0x42,4,0x7f});
        else if(id==120)r.rx({0x42,4,0x7f,0x50,0x12,0x7b});
        else{
            if(id==121)r.tick(500);
            if(id==130){r.rx({0x42,4,0x7f});r.tick(45);r.rx({0x50,0x11,0x78});}
            else r.rx(WakeFrames::SHORT_REPLY);
        }
        if((id>=117&&id<=121)||id==134){
            r.tick(7000);CHECK(b.writes==1&&b.resultCode==Failure&&!c.active());break;
        }
        if(id==122)r.rx({0x34,5,0x2a,0x21,0xff,74,0x8f});
        if(id==123)c.command(Stop,now);
        if(id==124)b.clear=false;
        r.tick(499);CHECK(b.writes==1);r.tick(1);
        if(id>=122&&id<=124){CHECK(b.writes==1&&c.state==Sleep&&!c.powered());break;}
        const uint8_t sample[]={0x24,3,0x50,5,0x72};
        CHECK(b.writes==2&&b.n==5&&!memcmp(b.tx,sample,5));
        if(id==125||id==138){r.tick(850);CHECK(b.writes==2&&!c.powered());break;}
        r.tick(15);if(id!=126)r.echo();
        uint8_t data[]={0x42,11,0xd0,5,0x3c,0x30,0xde,0,0,0,0,0,0};
        if(id==127)data[5]=0;
        if(id==128)data[7]=1;
        if(id==129)data[7]=255;
        if(id==135)data[3]=6;
        for(unsigned j=0;j<12;j++)data[12]^=data[j];
        if(id==136)data[12]^=1;
        r.rx(data);
        if(reading){
            CHECK(c.idle.done&&c.idle.value.millivolts==12510&&c.idle.value.tempPlus50==60);
            r.tick(2000);CHECK(b.writes==2&&!c.active());break;
        }
        if((id>=126&&id<=129)||id==135||id==136){
            r.tick(1000);CHECK(b.writes==2&&!c.powered()&&!c.active()&&b.resultCode!=Accepted);break;
        }
        CHECK(c.state==CheckWake&&!c.active()&&b.writes==2);
        r.tick(499);CHECK(b.writes==2);
        if(id==131)r.rx({0x34});
        r.tick(1,id==137);
        if(id==131||id==137){CHECK(b.writes==2&&!c.powered());break;}
        CHECK(b.writes==3&&b.tx[2]==0x2a&&b.tx[3]==0x21&&b.tx[4]==(id==133?20:40)&&b.tx[5]==74);
        CHECK(c.state==Starting&&!c.active());
        if(id==133){r.tick(1600);CHECK(!c.active()&&b.writes==3&&c.state==Stopping);break;}
        r.heatAck();CHECK(c.active()&&b.resultCode==Accepted);
        r.tick(15000);CHECK(b.writes==4&&b.tx[2]==0x44);break;
    }
    case 139:case 140:case 141:case 142:{
        bool hours=id==139||id==141;
        CHECK(c.readIdle(now,hours?Hours:Errors));
        r.tick(17000);r.tick(15);r.echo();r.rx({0x42,4,0x7f});
        r.tick(45);r.rx({0x50,0x11,0x78});
        if(id==141)r.rx({0x34});
        r.tick(499);CHECK(b.writes==1);r.tick(1);
        if(id==141){CHECK(c.idle.done&&!c.powered()&&b.writes==1);break;}
        CHECK(b.writes==2&&b.n==5&&b.tx[2]==(hours?0x50:0x56)&&b.tx[3]==(hours?6:1));
        if(id==142){r.tick(850);CHECK(c.idle.done&&!c.powered()&&b.writes==2);break;}
        r.tick(15);r.echo();
        uint8_t h[]={0x42,11,0xd0,6,0,9,2,1,55,0,12,0,0};
        for(unsigned j=0;j<12;j++)h[12]^=h[j];
        if(hours)r.rx(h);else r.rx({0x42,4,0xd6,1,0,0x91});
        CHECK(c.idle.done&&c.idle.sample.length==(hours?8:1)&&!c.idle.verifiedWake&&!c.powered());
        CHECK(b.writes==2&&!c.active());break;
    }
    case 143:{
        OneShot q;Reading v;
        CHECK(q.begin(now,Sample));q.echo=true;
        const uint8_t a[]={0x42,11,0xd0,5,0x46,0x38,0x22,1,7,0xd0,0,0,0x16};
        CHECK(q.parse(a,sizeof a,v)&&q.heatRaw==2000&&v.millivolts==14370);
        Frame f;f.command=Sample;f.phase=Result;f.transaction=1;f.version=2;
        uint8_t dst[2]={};
        memcpy(f.token,"R5",2);
        CHECK(!powerTail(f,&v,&q,dst));
        memcpy(f.token+6,"P16",3);
        CHECK(powerTail(f,&v,&q,dst)==2&&dst[0]==0xd0&&dst[1]==7);
        f.version=4;q.heatRaw=0;
        CHECK(powerTail(f,&v,&q,dst)==2&&!dst[0]&&!dst[1]);
        v.millivolts=0;CHECK(!powerTail(f,&v,&q,dst));break;
    }
    case 144:{
        SampleQueue queue;Frame f;f.version=2;f.command=Sample;f.transaction=5;
        memcpy(f.token,"R5",2);
        CHECK(!queue.offer(f,now,false,11001));
        CHECK(queue.offer(f,now,false,10000)&&!queue.offer(f,now,false,1));
        CHECK(!queue.expired(now+11999)&&queue.expired(now+12000));
        CHECK(SampleQueue::delay(now+10500,now)==9500&&SampleQueue::delay(now+20100,now)==0);
        queue.clear();f.command=Heat;CHECK(!queue.offer(f,now,true,1000));
        f.command=Sample;CHECK(queue.offer(f,now,true,20000)&&queue.expired(now+25000));
        queue.clear();f.command=Hours;CHECK(!queue.offer(f,now,true,20000));
        f.version=4;CHECK(queue.offer(f,now,true,20000)&&queue.pending.command==Hours);
        queue.clear();f.command=Errors;CHECK(queue.offer(f,now,false,11000)&&queue.pending.command==Errors);
        queue.clear();f.command=Stop;CHECK(!queue.offer(f,now,true,10));
        break;
    }
    case 145:{
        r.wake();r.heatAck();r.tick(13500);
        OneShot q;CHECK(!c.measure(q,now));r.tick(1500);
        CHECK(c.state==Keep&&b.tx[2]==0x44);r.echo();r.rx({0x42,3,0xc4,0,0x85});
        CHECK(!c.measure(q,now));r.tick(150);CHECK(c.measure(q,now)&&b.tx[3]==5);break;
    }
    case 146:{
        EventRecord item,connected;Frame f;
        f.version=4;f.command=Sample;f.phase=Result;f.outcome=Active;
        memset(f.token,0x55,sizeof f.token);
        Reading v{70,1,14370};OneShot q;q.heatRaw=2000;
        item.command(f,false,0,0,&v,&q);
        CHECK(item.bytes[0]==4&&item.bytes[7]==2&&item.bytes[16]==0xd0&&item.bytes[17]==7);
        for(auto x:item.bytes)CHECK(x!=0x55);
        connected.bluetooth(2,0x13);
        CHECK(connected.bytes[0]==4&&!connected.bytes[1]&&connected.bytes[2]==2&&connected.bytes[3]==0x13);
        for(unsigned j=4;j<24;j++)CHECK(!connected.bytes[j]);
        break;
    }
    case 147:case 148:case 149:case 150:case 151:{
        CHECK(!c.readIdle(now,Errors,true)&&!c.readIdle(now,Sample,true));
        CHECK(c.readIdle(now,Hours,true));
        r.tick(16999);CHECK(!b.writes);r.tick(1);r.tick(15);r.echo();
        r.rx({0x42,4,0x7f,0x50,0x11,0x78});r.tick(500);
        CHECK(b.writes==2&&b.tx[2]==0x50&&b.tx[3]==6);
        r.tick(15);r.echo();
        uint8_t h[]={0x42,11,0xd0,6,0,9,2,1,55,0,12,0,0};
        for(unsigned j=0;j<12;j++)h[12]^=h[j];
        if(id==151)h[12]^=1;
        r.rx(h);
        if(id==151){CHECK(c.idle.done&&!c.powered()&&b.writes==2);break;}
        CHECK(!c.idle.done&&c.idle.secondRead&&c.powered()&&c.idle.hours[1]==9);
        r.tick(499);CHECK(b.writes==2);
        if(id==148)r.rx({0x34});
        r.tick(1,id==149);
        if(id==148||id==149){CHECK(c.idle.done&&!c.powered()&&b.writes==2);break;}
        CHECK(b.writes==3&&b.tx[2]==0x56&&b.tx[3]==1);
        if(id==150){r.tick(850);CHECK(c.idle.done&&!c.idle.sample.length&&!c.powered());break;}
        r.tick(15);r.echo();r.rx({0x42,4,0xd6,1,0,0x91});
        CHECK(c.idle.done&&c.idle.sample.length==1&&!c.idle.verifiedWake&&!c.powered());
        CHECK(b.writes==3&&!c.active()&&c.idle.coolingDown());
        break;
    }
    case 152:{
        SampleQueue q;Frame f;f.command=Hours;f.version=4;f.transaction=19;
        memcpy(f.token,"R5",2);memcpy(f.token+3,"D17",3);f.token[6]=1;
        CHECK(bothReads(f)&&q.offer(f,now,false,20000)&&!q.expired(now+20000)&&q.expired(now+25000));
        f.phase=Result;
        OneShot response;response.kind=Errors;response.length=59;response.data[0]=29;
        uint8_t h[8]={4,5,6}, out[68]={};out[67]=30;
        CHECK(diagnosticTail(f,response,h,out)==67&&out[0]==4&&out[8]==29&&out[67]==30);
        response.data[0]=30;CHECK(!diagnosticTail(f,response,h,out));
        f.version=2;CHECK(!diagnostic17(f)&&!bothReads(f));break;
    }
    default: return -1;
    }
    return 0;
}
