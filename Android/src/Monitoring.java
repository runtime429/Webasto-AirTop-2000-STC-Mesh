package de.vito.fernwaerme;
import static de.vito.fernwaerme.Wire.*;

// No readings retained between packets. Poll only while Session has a verified link.
final class Monitoring {
    private int misses;
    private boolean missedRadio;
    void radioTimeout(int command){
        if(command==SAMPLE||command==STATUS||command==INFO)missedRadio=true;
    }
    // A matched sensor response already includes the result of a fresh probe.
    // After radio loss a later status may be our first proof of reachability.
    boolean resumeSample(int command,Result r){
        if(command==SAMPLE){missedRadio=false;return false;}
        if(!missedRadio||(command!=STATUS&&command!=INFO)||r==null||
            (r.code!=5&&!r.active()))return false;
        missedRadio=false;return true;
    }
    // R6/R7 protect the bus for 20 s after the end of an idle probe.
    static final long RETRY_MS=21000L;
    static String readFailure(int code){
        switch(code){
            case 0x81:return "Empfänger beschäftigt";
            case 0x82:return "Messpause am T114";
            case 0x83:return "Verkehr auf dem W-Bus";
            case 0x84:return "W-Bus nicht frei";
            case 0x85:return "Kein Echo beim Aufwecken";
            case 0x86:return "Keine Initialisierung";
            case 0x87:return "MultiControl-Abfrage fehlt";
            case 0x88:return "Antwort auf MultiControl fehlt";
            case 0x89:return "W-Bus · Unerwartete Aufweckfolge (0x89)";
            case 0x8a:return "Echo der Sensorabfrage fehlt";
            case 0x8b:return "Sensor antwortet nicht";
            case 0x8c:return "Ungültige Sensorantwort";
            case 0x8d:return "Messung unterbrochen";
            case 0x8e:return "Unvollständiges Telegramm";
            default:return "Kein gültiger Messwert";
        }
    }
    static String readNotice(Result r,boolean retry){
        return readFailure(r.readError)+(retry?" · Neuer Versuch in 21 s":"");
    }
    // One extra read per unsuccessful measurement, never repeat control commands.
    static boolean retry(int cmd,Result r,boolean wasActive,boolean repeated){
        if(cmd!=SAMPLE||repeated||measured(r))return false;
        if(r==null)return true;
        if(r.readError==0x8d)return false;
        return r.code==6||(r.code==5&&!wasActive)||(r.code==3&&wasActive);
    }
    // Chosen display scale, not a radio sensitivity limit or delivery probability.
    static int strength(int dbm){
        if(dbm>=0||dbm< -160)return -1;
        return Math.max(0,Math.min(100,Math.round((dbm+130)*100f/80)));
    }
    static String reception(int percent){
        return "LoRa-Empfang  "+(percent<0?"–":percent+" %");
    }
    static String elapsedLabel(long ms){
        return ms<0?"":String.format(java.util.Locale.GERMANY,"\nAbruf inkl. W-Bus · %.1f s",ms/1000.0);
    }
    static int poll(boolean legacyInfo,boolean active){
        return poll(legacyInfo,active,false);
    }
    static int poll(boolean legacyInfo,boolean active,boolean opening){
        return opening?SAMPLE:legacyInfo?INFO:active?SAMPLE:STATUS;
    }
    static long delay(int command, Result r, boolean wasActive){
        if(r.code==3)return 10000L; // may be in the start sequence
        if(r.active()){
            if(command!=SAMPLE)return 2500L;
            return 30000L;
        }
        if(command==START||command==ADJUST||command==STOP||wasActive)return 5000L;
        return 60000L;
    }
    boolean warn(int command,Result r){
        if(!r.active() || r.mv>0)misses=0;
        else if(command==SAMPLE)return ++misses==3;
        return false;
    }
    static boolean measured(Result r){return r!=null&&(r.active()||r.code==5)&&r.mv>0;}
    static String temperatures(Result r){
        if(!r.active())return measured(r)?"Ist "+r.temp+" °C":"Ist –";
        return "Ist "+(measured(r)?r.temp+" °C":"–")+" · Soll "+r.target+" °C";
    }
    static String remaining(Result r){return ((r.left+59)/60)+" min übrig";}
    static String label(Result r){
        String s=Alerts.label(r.code);
        return r.active()?s+"\n"+temperatures(r)+" · "+remaining(r):s;
    }
}
