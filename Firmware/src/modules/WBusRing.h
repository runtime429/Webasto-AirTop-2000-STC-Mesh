#pragma once
#include <stdint.h>
#include <string.h>

// The controller is the sole writer. Storage commits sealed pages from another task.
namespace webasto {
template<class Store> struct WBusRing {
    static constexpr unsigned pages=32, pageSize=4096, header=32;
    static constexpr uint32_t magic=0x32314257;
    struct alignas(4) Page {
        uint32_t signature,first,session,started;
        uint64_t wall;
        uint16_t entries,used;
        uint32_t crc;
        uint8_t bytes[pageSize-header];
    };
    static_assert(sizeof(Page)==pageSize,"ring page");
    Store store{};
    Page ram[2]{};
    struct Entry {uint32_t first;uint16_t entries;};
    Entry index[pages]{};
    unsigned slot=0,front=0;
    uint32_t next=1,active=0,began=0,since=0;
    uint64_t utc=0;
    bool scanned=false,pending=false,error=false,seal=false;
    bool viaRadio=false;
    // Keep an extended uptime for captures longer than one millis() cycle.
    uint64_t age=0;
    uint32_t updated=0;
    void advance(uint32_t now){
        if(active){age+=uint32_t(now-updated);updated=now;}
    }
    uint8_t recordingState()const {return error?3:active?(viaRadio?2:1):0;}
    static uint32_t checksum(const Page &p){
        uint32_t v=~0u;
        auto raw=reinterpret_cast<const uint8_t*>(&p);
        for(unsigned i=0;i<header+p.used;i++){
            if(i>=28&&i<32)continue;
            v^=raw[i];for(int j=0;j<8;j++)v=(v>>1)^((0u-(v&1u))&0xedb88320u);
        }
        return ~v;
    }
    static bool valid(const Page &p){
        if(p.signature!=magic||!p.first||!p.session||!p.entries||p.used>sizeof p.bytes||
           p.first+p.entries<p.first||checksum(p)!=p.crc)return false;
        unsigned pos=0;
        for(unsigned i=0;i<p.entries;i++){
            if(pos+6>p.used||p.bytes[pos]<1||p.bytes[pos]>7||p.bytes[pos+1]>60)return false;
            pos+=6+p.bytes[pos+1];
        }
        return pos==p.used;
    }
    const Page &page(unsigned s) const {return *static_cast<const Page*>(store.read(s));}
    void mount(){
        if(scanned)return;
        scanned=true;
        if(!store.available()){error=true;return;}
        for(unsigned s=0;s<pages;s++){
            const Page &p=page(s);
            if(!valid(p))continue;
            index[s]={p.first,p.entries};
            if(p.first+p.entries>next){next=p.first+p.entries;slot=(s+1)%pages;}
        }
    }
    void commit(){
        Page &p=ram[front];
        if(!p.entries||pending||error)return;
        p.crc=checksum(p);
        if(!store.submit(slot,&p)){error=true;return;}
        index[slot]={};pending=true;front^=1;ram[front].entries=0;seal=false;
    }
    void poll(uint32_t now){
        advance(now);
        if(pending){
            int result=store.result();
            if(result){
                const Page &p=ram[front^1];
                if(result>0)index[slot]={p.first,p.entries};else error=true;
                pending=false;slot=(slot+1)%pages;
            }
        }
        if(!pending&&ram[front].entries&&(seal||uint32_t(now-since)>=120000))commit();
    }
    void add(uint8_t kind,uint32_t now,const uint8_t *bytes,unsigned n){
        if(!active||error||kind<1||kind>7||n>60)return;
        if(ram[front].entries&&ram[front].used+6+n>sizeof ram[front].bytes)commit();
        Page &p=ram[front];
        if(!p.entries){
            memset(&p,0xff,sizeof p);
            p.signature=magic;p.session=active;p.first=next;p.started=began;
            // Top 16 bits count 2^32 ms epochs at the first event on this page.
            // A buffered UART block may start just before the most recent poll.
            uint64_t elapsed=age+int32_t(now-updated);
            p.wall=utc|((elapsed>>32)<<48);
            p.entries=p.used=0;since=now;
        }
        if(p.session!=active||p.used+6+n>sizeof p.bytes||next==UINT32_MAX){error=true;return;}
        uint8_t *dst=p.bytes+p.used;
        dst[0]=kind;dst[1]=n;memcpy(dst+2,&now,4);
        if(n)memcpy(dst+6,bytes,n);
        p.used+=6+n;++p.entries;++next;
    }
    bool start(uint32_t id,uint64_t wall,uint32_t now,bool radio=false){
        mount();poll(now);
        if(!id||!wall||error||active||seal)return false;
        viaRadio=radio;age=0;updated=now;active=id;utc=wall;began=now;add(1,now,nullptr,0);return !error;
    }
    void stop(uint32_t now){
        if(!active)return;
        add(2,now,nullptr,0);active=0;seal=true;commit();
    }
    uint32_t oldest()const {
        uint32_t result=next;
        for(const auto &item:index)if(item.entries&&item.first<result)result=item.first;
        for(const Page &p:ram)if(p.entries&&p.first<result)result=p.first;
        return result;
    }
    const Page *locate(uint32_t seq)const {
        for(const Page &p:ram)if(p.entries&&seq-p.first<p.entries)return &p;
        for(unsigned i=0;i<pages;i++)if(index[i].entries&&seq-index[i].first<index[i].entries)return &page(i);
        return nullptr;
    }
    uint32_t seek(uint32_t seq)const {
        if(seq>next)seq=0;
        if(locate(seq))return seq;
        uint32_t best=next;
        for(const auto &i:index)if(i.entries&&i.first>=seq&&i.first<best)best=i.first;
        for(const Page &p:ram)if(p.entries&&p.first>=seq&&p.first<best)best=p.first;
        return best;
    }
    unsigned encode(uint32_t seq,uint8_t *out)const {
        const Page *p=locate(seq);if(!p)return 0;
        unsigned pos=0;
        for(uint32_t i=p->first;i<seq;i++)pos+=6+p->bytes[pos+1];
        auto b=p->bytes+pos;
        uint32_t stamp;memcpy(&stamp,b+2,4);
        uint32_t elapsed=stamp-p->started;
        memcpy(out+8,&seq,4);out[12]=b[0];memcpy(out+13,&p->session,4);
        uint32_t firstStamp;memcpy(&firstStamp,p->bytes+2,4);
        uint64_t wall=p->wall;
        if(elapsed<firstStamp-p->started && firstStamp-p->started-elapsed>0x80000000u)wall+=1ULL<<48;
        memcpy(out+17,&stamp,4);memcpy(out+21,&elapsed,4);memcpy(out+25,&wall,8);
        memcpy(out+33,b+6,b[1]);return 33+b[1];
    }
    uint32_t token=0,cursor=0,end=0;
    bool status=false;
    void request(uint32_t requestId,uint32_t from){
        mount();token=requestId;cursor=seek(from);end=next;
        if(end-cursor>12)end=cursor+12;
        status=true;
    }
    template<class Send> void transmit(Send send){
        if(!token)return;
        uint8_t out[96]={};memcpy(out,"RG12",4);memcpy(out+4,&token,4);
        if(status){
            uint32_t first=oldest();
            memcpy(out+8,&next,4);memcpy(out+13,&first,4);memcpy(out+17,&active,4);
            memcpy(out+21,&cursor,4);out[25]=end-cursor;out[26]=error?1:0;
            if(send(out,27))status=false;
        }else if(cursor<end){
            unsigned size=encode(cursor,out);
            if(!size){token=0;return;}
            if(send(out,size))++cursor;
        }
        if(!status&&cursor==end)token=0;
    }
};
}
