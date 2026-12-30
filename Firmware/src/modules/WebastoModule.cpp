#include "configuration.h"
#if defined(HELTEC_T114) || defined(SEEED_XIAO_NRF52840_KIT)
#include "MeshService.h"
#include "NodeDB.h"
#include "SinglePortModule.h"
#include "HardwareRNG.h"
#include "main.h"
#include "WebastoLink.h"
#include "AirTopPair.h"
#include "../platform/nrf52/W447Ota.h"
#ifdef HELTEC_T114
#include "WebastoTelemetry.h"
#include "WBusDebug.h"
#include "T114Storage.h"
#include "WBusRing.h"
#include <nrf_gpio.h>
#else
extern void w447Tick();
#endif
namespace webasto {
class WebastoModule : public SinglePortModule, private concurrency::OSThread {
  public:
    WebastoModule():SinglePortModule("webasto",meshtastic_PortNum_PRIVATE_APP),OSThread("Webasto") {}
  private:
    bool initialized = false, idleConfigured=false;
    Frame inbox{};
    bool queued = false;
    void transmit(const Frame &f,const Reading *reading=nullptr,const OneShot *diagnostic=nullptr) {
#ifdef HELTEC_T114
        // Version 4 is an internal route tag. It is never accepted from LoRa.
        if(f.version==4){
            uint8_t bytes[96]={};
            memcpy(bytes,&f,28);bytes[1]=2;
            unsigned n=28;
            if(reading&&f.phase==Result){
                memcpy(bytes+28,reading,4);n=32;
                if(diagnostic && diagnostic==&controller.idle.sample && controller.idle.secondRead && diagnostic->length){
                    unsigned tail=diagnosticTail(f,*diagnostic,controller.idle.hours,bytes+28);
                    if(tail)n=28+tail;
                }else if(diagnostic && diagnostic->length && diagnostic->kind==f.command){
                    n+=diagnostic->length;
                    memcpy(bytes+32,diagnostic->data,diagnostic->length);
                }else if(f.command==Info||(readTag(f)&&f.token[2]==1)){
                    snprintf((char*)bytes+32,24,"R17-%s",optstr(APP_VERSION));n=56;
                }
            }
            n+=powerTail(f,reading,diagnostic,bytes+n);
            recordLink(f,false,0,0,reading,diagnostic);
            directReply(bytes,n);
            return;
        }
#endif
        auto *p = allocDataPacket();
        if (!p) return;
        p->to = peer;
        p->pki_encrypted = true;
        p->public_key.size = 32;
        memcpy(p->public_key.bytes,peerKey,32);
        p->want_ack = true;
        p->priority = meshtastic_MeshPacket_Priority_RELIABLE;
        p->decoded.payload.size = sizeof(f);
        memcpy(p->decoded.payload.bytes,&f,sizeof(f));
        if (reading && f.version==2 && f.phase==Result) {
            memcpy(p->decoded.payload.bytes+sizeof(f),reading,sizeof(*reading));
            p->decoded.payload.size=sizeof(Report);
            if(f.command==Info || (readTag(f) && f.token[2]==1)){
                auto tail=p->decoded.payload.bytes+sizeof(Report);
                memset(tail,0,24);
                snprintf((char*)tail,24,"R17-%s",optstr(APP_VERSION));
                p->decoded.payload.size+=24;
            }
        }
#ifdef HELTEC_T114
        // Explicit opt-in keeps R12 clients and Bluetooth reports byte-compatible.
        if(reading && f.phase==Result && f.wantsRecorderStatus())
            p->decoded.payload.bytes[p->decoded.payload.size++]=archive.recordingState();
        p->decoded.payload.size+=powerTail(f,reading,diagnostic,p->decoded.payload.bytes+p->decoded.payload.size);
#endif
        if((f.command==Update || f.command==DirectOn) && f.phase==Result && f.outcome==Accepted) {
            if(!otaTicket(p->decoded.payload.bytes+sizeof(f)))return;
            p->decoded.payload.size=sizeof(f)+12;
        }
        LOG_INFO("WB TX op=%u phase=%u result=%u remain=%us",f.command,f.phase,f.outcome,(unsigned)f.remaining);
#ifdef HELTEC_T114
        recordLink(f,false,0,0,reading,diagnostic);
#endif
        service->sendToMesh(p);
    }
    ProcessMessage handleReceived(const meshtastic_MeshPacket &p) override {
        if (!initialized || !paired || p.to!=selfId || p.from!=peer || p.via_mqtt || !p.pki_encrypted || p.public_key.size!=32 ||
            memcmp(p.public_key.bytes,peerKey,32) || p.decoded.payload.size!=sizeof(Frame)) return ProcessMessage::CONTINUE;
        Frame f;
        memcpy(&f,p.decoded.payload.bytes,sizeof(f));
#ifdef HELTEC_T114
        if(f.radioInput())recordLink(f,true,p.rx_rssi,p.rx_snr,nullptr,nullptr);
#endif
        if (f.radioInput() && (!queued || f.command==Stop || inbox.command==ListenOnBoot)) {
            inbox=f;
            queued=true;
        }
        return ProcessMessage::CONTINUE;
    }
    int32_t runOnce() override {
        if (!initialized) {
            loadPair();
            if(!paired || !profileOK()){
#ifdef HELTEC_T114
                if(!moduleConfig.serial.enabled && config.position.gps_mode==meshtastic_Config_PositionConfig_GpsMode_NOT_PRESENT){
                    if(!idleConfigured){init();idleConfigured=true;}
                }
#else
                w447Tick();
#endif
                return 500;
            }
            if (nodeDB->getNodeNum()!=selfId || moduleConfig.serial.enabled ||
                config.position.gps_mode!=meshtastic_Config_PositionConfig_GpsMode_NOT_PRESENT) {
                LOG_ERROR("WB disabled: check identity, GPS and serial config");
                return disable();
            }
            if(!idleConfigured)init();
            initialized=true;
            LOG_INFO("WB v1+v2 ready peer=%x profile=24C/40min",(unsigned)peer);
        }
        if (queued) {
            queued=false;
            LOG_INFO("WB RX op=%u phase=%u result=%u remain=%us",inbox.command,inbox.phase,inbox.outcome,(unsigned)inbox.remaining);
            receive(inbox,millis());
        }
        return poll(millis());
    }

#ifndef HELTEC_T114
    StartupNotice startup{};
    Button button{};
    Frame outgoing{};
    uint32_t opened=0, sent=0, ledAt=0, ledDuration=0;
    bool waiting=false, retry=false, blinking=false, pending=false, deferConfirm=false;
    uint8_t led=0;
    void rgb(uint8_t mask) {
        digitalWrite(11, (mask&1)?LOW:HIGH);
        digitalWrite(13, (mask&2)?LOW:HIGH);
        digitalWrite(12, (mask&4)?LOW:HIGH);
    }
    void show(uint8_t color, uint32_t duration, bool blink=false) {
        ledAt=millis();
        ledDuration=duration;
        blinking=blink;
        led=color;
        rgb(color);
    }
    void init() {
        pinMode(6,INPUT_PULLUP);
        startup.initializedAt=millis();
        for (int i=11;i<=13;++i) { digitalWrite(i,HIGH); pinMode(i,OUTPUT); }
        rgb(0);
    }
    void begin(Command cmd,uint32_t now) {
        if (waiting && cmd==Status) return;
        Frame f;
        f.command=cmd;
        if (!HardwareRNG::fill((uint8_t*)&f.transaction,4) || !f.transaction) { show(1,1800); return; }
        outgoing=f;
        waiting=true;
        retry=pending=deferConfirm=false;
        opened=sent=now;
        show(0,0);
        transmit(outgoing);
    }
    void receive(const Frame &f,uint32_t now) {
        if (!waiting || outgoing.transaction!=f.transaction || outgoing.command!=f.command) return;
        if (f.phase==Challenge && outgoing.phase==Open && !due(opened,18000)) {
            outgoing=f;
            outgoing.phase=Confirm;
            sent=now;
            retry=false;
            show(4,500);
            deferConfirm=true; // Leave the radio free to finish the routing ACK.
        } else if (f.phase==Result && outgoing.phase==Confirm && f.matches(outgoing)) {
            if (f.outcome==Pending) { pending=true; return; }
            waiting=false;
            switch(f.outcome) {
            case Active: case Accepted: show(2,2000); break;
            case Stopped: show(2,800,true); break;
            case Idle: show(4,1200,true); break;
            case Busy: case Cooling: show(3,1800); break;
            default: show(1,2500); break;
            }
        }
    }
    int32_t poll(uint32_t now) {
        w447Tick();
        if(!waiting && digitalRead(6)!=LOW)otaPoll();
        auto cmd=button.poll(digitalRead(6)==LOW,now);
        if (cmd!=None) begin(cmd,now);
        if(!startup.sent && due(startup.initializedAt,1000)){
            Frame notice{};
            uint32_t nonce=0;
            if(waiting || due(startup.initializedAt,5000))startup.sent=true;
            else if(HardwareRNG::fill((uint8_t*)&nonce,sizeof(nonce)) && startup.make(now,nonce,notice)){
                transmit(notice);
                LOG_INFO("WB R6 startup notice");
            }
        }
        if (waiting && deferConfirm) {
            if (due(sent,2000)) {
                deferConfirm=false;
                sent=now;
                transmit(outgoing);
            }
        } else if (waiting) {
            if (due(sent,outgoing.phase==Open?18000:45000)) {
                waiting=false;
                show(1,2400,true);
                LOG_WARN("WB no final confirmation");
            } else if (!retry && !pending && due(sent,8500)) {
                retry=true;
                transmit(outgoing);
            } else if (pending && retry==false && due(sent,32000)) {
                retry=true;
                transmit(outgoing);
            }
        }
        if (led) {
            if (due(ledAt,ledDuration)) { led=0; rgb(0); }
            else rgb(blinking && ((uint32_t(millis()-ledAt)/200)%2) ? 0:led);
        }
        return 20;
    }
#else
    static constexpr int txPin=28, rxPin=30, enablePin=29, stopPin=31;
    Gate gate{}, reader{}, recordGate{};
    ReadWindow reads{};
    StartupWindow startups{};
    OneShot query{};
    Frame readingRequest{},idleRequest{};
    SampleQueue deferred{};
    bool queried=false;
    uint32_t lastQuery=0;
    Frame latest{}, updateRequest{};
    uint32_t updateBegan=0;
    bool updating=false,offered=false;
    void finishUpdate(bool error) {
        otaClose();
        if(updating)controller.cancelWatch();
        if(error && !offered){
            updateRequest.phase=Result;
            updateRequest.outcome=Busy;
            transmit(updateRequest);
        }
        updating=offered=false;
        updateRequest=Frame{};
    }
    void updatePoll(uint32_t now,bool held) {
        if(!updating)return;
        if(held || !controller.watch.listening || controller.state!=Sleep ||
           !port.lineClear() || int32_t(controller.watch.quietSince-updateBegan)>0 ||
           due(updateBegan,317500)){
            finishUpdate(true);return;
        }
        if(!offered && controller.watch.credit(now)==busSilenceMs) {
            if(!otaOpen(updateRequest.token)){finishUpdate(true);return;}
            offered=true;
            updateRequest.phase=Result;
            updateRequest.outcome=Accepted;
            transmit(updateRequest);
        }
        if(offered){
            if(!otaAlive()){finishUpdate(false);return;}
            if(otaReady() && port.lineClear()){
                controller.cancelWatch();
                otaPoll();
                finishUpdate(false);
            }
        }
    }
    bool localHeld=false;
    WBusDebug capture;
    WBusRing<T114Storage> archive;
    void recordLink(const Frame &f,bool rx,int16_t rssi,float snr,const Reading *value,const OneShot *sample){
        if(!archive.active)return;
        capture.flush();
        EventRecord item;
        item.command(f,rx,rssi,snr,value,sample);
        archive.add(rx?5:6,millis(),item.bytes,sizeof item.bytes);
    }
    void bluetoothEvents(){
        traceBluetooth(archive.active!=0);
        uint8_t event,status;
        for(unsigned n=0;n<16&&archive.active&&nextBluetoothEvent(event,status);n++){
            capture.flush();
            EventRecord item;
            item.bluetooth(event,status);
            archive.add(5,millis(),item.bytes,sizeof item.bytes);
        }
    }
    bool restoreChecked=false;
    bool stopArchive(uint32_t now){
        if(!archive.store.disable())return false;
        if(archive.active)finishArchive(now);
        return true;
    }
    void finishArchive(uint32_t now){
        traceBluetooth(false);
        capture.flush();archive.stop(now);capture.sink=nullptr;capture.reset();
    }
    bool beginArchive(uint32_t id,uint64_t wall,uint32_t now,bool radio,bool restore=false){
        if(capture.enabled||(!restore&&(wall<1577836800000ULL||wall>=4102444800000ULL))||
           !archive.start(id,wall,now,radio))return false;
        if(!restore&&!archive.store.enable(peer)){
            archive.stop(now);return false;
        }
        capture.reset();
        capture.context=&archive;
        capture.sink=[](void *ctx,uint8_t kind,uint32_t at,const uint8_t *b,unsigned n){
            static_cast<WBusRing<T114Storage>*>(ctx)->add(kind,at,b,n);
        };
        capture.control(WBusDebug::Start,id,now);
        return true;
    }
    void archivePoll(uint32_t now){
        archive.poll(now);
        if(!restoreChecked){
            restoreChecked=true;
            if(archive.store.enabled(peer)){
                // No trusted UTC at boot. Start a new relative-time segment.
                uint32_t id=0;
                if(!HardwareRNG::fill((uint8_t*)&id,4)||!id){archive.mount();id=archive.next;}
                if(!beginArchive(id,1,now,true,true))archive.error=true;
            }
        }
        if(archive.active&&archive.error)finishArchive(now);
        if(archive.token&&!ringConnected())archive.token=0;
        uint8_t cmd[28];
        if(!ringTake(cmd))return;
        uint32_t token,from,id;uint64_t wall;
        memcpy(&token,cmd+4,4);memcpy(&from,cmd+9,4);memcpy(&id,cmd+13,4);memcpy(&wall,cmd+17,8);
        if(!token)return;
        // Old apps promise a bounded session. Require explicit consent for persistent mode.
        if(cmd[8]==2&&cmd[25]==13)beginArchive(id,wall,now,false);
        else if(cmd[8]==3&&id&&id==archive.active)stopArchive(now);
        archive.request(token,from);
    }
    uint32_t resetAt=0;
    struct Port {
        WebastoModule &owner;
        bool physical=false;
        void settle() { delayMicroseconds(100); }
        void enable(bool on) { digitalWrite(enablePin,on?HIGH:LOW); }
        void recessive() {
            digitalWrite(txPin,HIGH);
            pinMode(txPin,OUTPUT);
        }
        void releaseTx() {
            if (Serial2) Serial2.end();
            // Avoid feeding the NCV7329's internal TXD pull-down while EN is low.
            nrf_gpio_cfg_default(txPin);
            pinMode(rxPin,INPUT_PULLUP);
        }
        void power(bool on) {
            if(owner.capture.enabled)on=true;
            if(on&&physical)return;
            physical=on;
            if (on) {
                recessive();
                Serial2.setPins(rxPin,txPin);
                Serial2.begin(2400,SERIAL_8E1);
                enable(true);
            } else {
                linSleep(*this,false);
            }
        }
        bool lineClear() { return digitalRead(rxPin)==HIGH && Serial2.available()==0; }
        void trace(const uint8_t *b, unsigned n) {
            // The raw tap runs before parsing. Never log bytes to Meshtastic.
            Reading value;
            if (owner.query.parse(b,n,value)) {
                owner.report(owner.readingRequest,value,&owner.query);
                owner.query=OneShot{};
            }
        }
        void write(const uint8_t *b, unsigned n) {
            uint32_t began=millis();
            unsigned sent=Serial2.write(b,n);
            if(sent)owner.capture.transmit(b,sent,began);
        }
        void logState(State state) { LOG_INFO("WB state=%u",state); }
        void result(Outcome r) { owner.answer(r); }
    } port{*this};
    Controller<Port> controller{port};
    void init() {
        digitalWrite(enablePin,LOW);
        pinMode(enablePin,OUTPUT);
        pinMode(stopPin,INPUT_PULLUP);
        port.power(false);
        // The T114 V2's switched supply feeds the NeoPixels and GNSS header.
        if (!moduleConfig.ambient_lighting.led_state) {
            nrf_gpio_cfg_default(NEOPIXEL_DATA);
            nrf_gpio_cfg_default(PIN_GPS_STANDBY);
            digitalWrite(VEXT_ENABLE,!VEXT_ON_VALUE);
        }
        LOG_INFO("WB idle v2 Vext=%u RXboost=%u",moduleConfig.ambient_lighting.led_state,
                 config.lora.sx126x_rx_boosted_gain);
    }
    void answer(Outcome r) {
        latest.phase=Result;
        latest.outcome=r;
        latest.remaining=controller.remaining(millis());
        transmit(latest);
    }
    void report(Frame f,Reading value={},const OneShot *diag=nullptr) {
        f.phase=Result;
        f.outcome=controller.status();
        f.remaining=controller.remaining(millis());
        f.reserved=controller.reason;
        if (controller.active()) { f.temperature=controller.target; f.duration=controller.runtime; }
        transmit(f,&value,diag);
    }
    // A matched, non-final BLE progress reply. No additional W-Bus or LoRa packets.
    void waitStatus(Frame f,uint8_t stage,uint32_t ms){
        if(!diagnostic17(f)||!directConnected())return;
        f.phase=Result;f.version=2;f.outcome=Pending;
        uint8_t bytes[32]={};memcpy(bytes,&f,28);
        bytes[28]=17;bytes[29]=stage;bytes[30]=uint8_t((ms+999)/1000);
        directReply(bytes,sizeof bytes);
    }
    bool startIdle(const Frame &f,uint32_t now){
        if(!controller.readIdle(now,f.command,bothReads(f)))return false;
        idleRequest=f;
        waitStatus(f,2,busSilenceMs-uint32_t(now-controller.idle.began));
        return true;
    }
    bool measureNow(const Frame &f,uint32_t now){
        if(queried&&SampleQueue::delay(now,lastQuery))return false;
        if(!controller.measure(query,now,f.command))return false;
        readingRequest=f;queried=true;lastQuery=now;
        return true;
    }
    void serviceSample(uint32_t now,bool stop){
        if(!deferred.full())return;
        Frame f=deferred.pending;
        if(f.version==4&&!directConnected()){deferred.clear();return;}
        if(stop||deferred.expired(now)||updating||controller.replyDue||gate.valid()||
           (deferred.running?!controller.active():controller.state!=Sleep)){
            deferred.clear();report(f,missing(stop?ReadError::Interrupted:ReadError::Busy));return;
        }
        if(query.waiting||controller.idle.busy())return;
        if(deferred.running?measureNow(f,now):startIdle(f,now))deferred.clear();
    }
    void readRequest(const Frame &f,uint32_t now) {
        bool diagnostic=f.command==Hours||f.command==Errors;
        if((f.command==Sample||diagnostic)&&!gate.valid()&&digitalRead(stopPin)!=LOW&&!query.waiting&&!deferred.full()){
            if(startIdle(f,now))return;
            if(measureNow(f,now))return;
            if(controller.state==Sleep&&controller.idle.coolingDown()&&!controller.idle.busy()&&
               deferred.offer(f,now,false,SampleQueue::delay(now,controller.idle.ended))){
                waitStatus(f,1,SampleQueue::delay(now,controller.idle.ended));return;
            }
            // Keep has priority. Retry in poll only while this heating run is active.
            uint32_t delayMs=queried?SampleQueue::delay(now,lastQuery):0;
            if((controller.state==Keep||controller.state==Running)&&!controller.replyDue&&
               controller.remaining(now)>3&&deferred.offer(f,now,true,delayMs?delayMs:1)){
                waitStatus(f,3,delayMs);return;
            }
        }
        if(f.command==Sample||diagnostic){
            ReadError error=ReadError::Busy;
            if(digitalRead(stopPin)==LOW)error=ReadError::Interrupted;
            else if(controller.state==Sleep){
                if(controller.idle.coolingDown())error=ReadError::Cooldown;
                else if(controller.watch.listening&&!port.lineClear())error=ReadError::LineLow;
            }
            report(f,missing(error));
        }else report(f);
    }
    void receive(const Frame &f,uint32_t now) {
        if(updating){
            if(f.command==Stop){
                finishUpdate(true);
            }else{
                if(f.command==Update && f.phase==Confirm && updateRequest.matches(f)){
                    if(offered)transmit(updateRequest);
                }else if(directRead(f)){
                    Frame denied=f;denied.phase=Result;denied.outcome=Busy;
                    Reading blank{};transmit(denied,&blank);
                }
                return;
            }
        }
        if(f.command==ListenOnBoot){
            if(startups.take(f) && !gate.valid() && !query.waiting && digitalRead(stopPin)!=LOW)
                controller.listenOnBoot(now);
            return;
        }
        bool readOnly=f.command==Status || f.command==Sample || f.command==Info || f.command==Hours || f.command==Errors;
        if(directRead(f)){
            if(reads.take(f))readRequest(f,now);
            return;
        }
        Gate &dialog=recorder(f.command)?recordGate:(readOnly?reader:gate);
        if (f.phase==Open) {
            if (dialog.valid() && dialog.pending.transaction==f.transaction && dialog.pending.command==f.command &&
                dialog.pending.version==f.version && dialog.pending.temperature==f.temperature && dialog.pending.duration==f.duration) {
                transmit(dialog.pending);
                return;
            }
            if (dialog.valid() && dialog.pending.command==Stop && f.command!=Stop) return;
            dialog.live=false;
            dialog.pending=f;
            dialog.pending.phase=Challenge;
            if (!HardwareRNG::fill(dialog.pending.token,sizeof(dialog.pending.token))) return;
            if(readTag(dialog.pending))dialog.pending.token[0]^=0x80;
            dialog.issued=now;
            dialog.live=true;
            transmit(dialog.pending);
            return;
        }
        if (f.phase!=Confirm) return;
        if (latest.matches(f)) { transmit(latest); return; }
        if (!dialog.consume(f)) return;
        if(recorder(f.command)){
            // No direct ticket, Bluetooth advertising or heater command is involved.
            Frame ack=f;ack.phase=Result;ack.remaining=0;
            bool before=capture.enabled;
            if(f.command==RecordOn){
                bool started=beginArchive(f.transaction,uint64_t(f.remaining)*1000,now,true);
                ack.outcome=started?Accepted:archive.error?Failure:Busy;
            }else{
                bool stopped=stopArchive(now);
                ack.outcome=!stopped?Failure:capture.enabled?Busy:Stopped;
            }
            // Radio commands execute before poll() snapshots the capture state.
            if(before!=capture.enabled)port.power(controller.powered());
            transmit(ack);
            return;
        }
        if(f.command==DirectOn || f.command==DirectOff){
            Frame ack=f;ack.phase=Result;
            if(f.command==DirectOn)ack.outcome=otaOpen(f.token,true)?Accepted:Busy;
            else ack.outcome=Accepted;
            transmit(ack);
            if(f.command==DirectOff)directEnd();
            return;
        }
        if(f.command==Update) {
            if(directActive() || archive.active || archive.pending || archive.seal || controller.state!=Sleep || controller.idle.busy() || controller.replyDue ||
               query.waiting || digitalRead(stopPin)==LOW || localHeld){
                Frame denied=f;denied.phase=Result;denied.outcome=Busy;transmit(denied);return;
            }
            controller.listenOnBoot(now);
            updateRequest=f;updateBegan=now;updating=true;offered=false;
            return;
        }
        if (readOnly && (f.version==2||f.version==4)) {
            readRequest(f,now);
            return;
        }
        if (f.command==Status || (controller.replyDue && f.command!=Stop)) {
            Frame report=f;
            report.phase=Result;
            report.outcome=f.command==Status?controller.status():Busy;
            report.remaining=controller.remaining(now);
            transmit(report);
            return;
        }
        latest=f;
        latest.phase=Result;
        if ((f.command==Heat || f.command==Adjust) && digitalRead(stopPin)==LOW) { answer(Busy); return; }
        if ((f.version==2||f.version==4) && f.command==Heat && controller.state!=Sleep) { answer(Busy); return; }
        controller.command(static_cast<Command>(f.command),now,f.temperature,f.duration);
        if (controller.replyDue) answer(Pending);
    }
    int32_t poll(uint32_t now) {
        directTick();
        bool wasCapturing=capture.enabled;
        archivePoll(now);
        bluetoothEvents();
        if(archive.active){
            capture.renewed=now;
            capture.tick(true,now);
        }else if(capture.session)capture.tick(debugConnected(),now);
        uint8_t kind;uint32_t id;
        if(debugTake(&kind,&id)&&!archive.active){
            if(kind==WBusDebug::Start&&capture.session!=id)capture.reset();
            capture.control(kind,id,now);
        }
        if(wasCapturing!=capture.enabled)port.power(controller.powered());
        Frame local{};
        if(directTake((uint8_t*)&local) && local.version==2 && (local.phase==Open||local.phase==Confirm)){
            local.version=4;
            if(local.valid() && ((local.command!=Hours&&local.command!=Errors)||directRead(local))){
                recordLink(local,true,0,0,nullptr,nullptr);
                receive(local,now);
            }
        }
        bool held=digitalRead(stopPin)==LOW;
        if (held && !localHeld) {
            gate.live=false;
            reader.live=false;
            if (controller.state==Sleep) {
                controller.sniff(now);
            }
        }
        localHeld=held;
        if (controller.powered() || capture.enabled) {
            for (unsigned i=0; i<128 && (controller.powered()||capture.enabled) && Serial2.available(); ++i) {
                int b=Serial2.read();
                if (b>=0){
                    uint32_t at=millis();
                    capture.receive(uint8_t(b),at);
                    if(controller.powered())controller.feed(uint8_t(b),at);
                }
            }
        }
        if(controller.idle.busy()&&diagnostic17(idleRequest)&&!directConnected())
            controller.idle.fail(millis(),ReadError::Interrupted);
        controller.tick(millis(),held);
        updatePoll(millis(),held);
        if(controller.idle.done){
            controller.idle.done=false;
            if(archive.active&&controller.idle.deviation[0]){
                capture.flush();
                archive.add(7,millis(),controller.idle.deviation,4);
            }
            if(idleRequest.transaction)report(idleRequest,controller.idle.value,&controller.idle.sample);
            memset(controller.idle.hours,0,sizeof controller.idle.hours);
            controller.idle.sample=OneShot{};
            idleRequest=Frame{};
            controller.idle.value=Reading{};
        }
        if (query.waiting && (controller.state!=Running || due(query.sent,850))) {
            query.waiting=false;
            report(readingRequest,missing(controller.state!=Running?ReadError::Interrupted:
                                          query.echo?ReadError::NoSensor:ReadError::NoSensorEcho));
        }
        serviceSample(millis(),held||digitalRead(stopPin)==LOW);
        if(capture.count)capture.drain(debugSend);
        if(archive.token)archive.transmit(ringSend);
        if(capture.enabled||capture.count||archive.token)return 15;
        if (!controller.powered()) {
            // LIN activity can latch standby. Pulse EN with TX recessive to re-enter sleep.
            if (digitalRead(rxPin)==LOW && due(resetAt,5000)) {
                linSleep(port,true);
                resetAt=now;
            }
            return 100;
        }
        return 15;
    }
#endif
};
} // namespace webasto
void setupWebasto() { new webasto::WebastoModule(); }
#endif
