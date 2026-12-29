package de.vito.fernwaerme;

// Receiver freshness is based on validated application replies, not the USB / GATT link.
// The normal idle poll interval is 60 s. No extra radio traffic for this indicator.
final class RadioContact {
    static final long FRESH_MS=90000;
    private volatile long last=-1;
    private volatile boolean missed;
    void answered(long now){last=now;missed=false;}
    void timeout(){missed=true;}
    void reset(){last=-1;missed=false;}
    boolean recent(long now){return !missed&&last>=0&&now>=last&&now-last<FRESH_MS;}
    String summary(long now){
        long at=last;
        if(at<0)return missed?"LoRa · T114 antwortet nicht":"LoRa · warte auf T114 …";
        long sec=Math.max(0,now-at)/1000;
        String age=sec<2?"gerade eben":sec<90?"vor "+sec+" s":
            sec<3600?"vor "+sec/60+" min":"vor "+sec/3600+" h";
        return (recent(now)?"T114 · LoRa-Antwort ":"LoRa unbestätigt · zuletzt ")+age;
    }
}
