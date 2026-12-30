package de.vito.fernwaerme;

import static de.vito.fernwaerme.Wire.*;

// One user-initiated group on the current direct link. No periodic diagnostics.
final class DiagnosticQueue {
    static final int TIME=1, FAULTS=2, BOTH=3;
    private int pending, running, selected, retries;
    private long pauseUntil, due, expires;
    private String phase="", result="";
    synchronized boolean busy(){return selected!=0;}
    synchronized boolean canAdd(int mask){return (selected&mask)!=mask;}
    synchronized void reset(){
        pending=running=selected=retries=0;
        pauseUntil=due=expires=0;
        phase=result="";
    }
    synchronized void offer(int mask,long now){
        if(mask<1||mask>BOTH)return;
        if(!busy()){
            expires=now+150000;
            due=Math.max(now,pauseUntil);
            phase=due>now?"Messpause":"Diagnose vorgemerkt";
        }
        pending|=mask&~selected;
        selected|=mask;
    }
    synchronized void measured(long now){
        pauseUntil=now+20000;
        if(busy()&&running==0){due=pauseUntil;phase="Messpause";}
    }
    synchronized Job take(long now,int revision,boolean active){
        if(!busy()||running!=0||pending==0||now<due||now>=expires)return null;
        boolean together=pending==BOTH&&revision>=17&&!active;
        running=together?BOTH:(pending&TIME)!=0?TIME:FAULTS;
        pending&=~running;
        Job job=new Job(running==FAULTS?ERRORS:HOURS,24,40,now);
        if(revision>=17)job.diagnostic17(together,now);
        phase="Diagnose wird gelesen";due=0;
        return job;
    }
    synchronized boolean expired(long now){return busy()&&now>=expires;}
    synchronized String label(long now,boolean sampling){
        if(!busy())return "";
        String what=selected==BOTH?"Beide Abfragen":selected==TIME?"Betriebsstunden":"Fehlerspeicher";
        if(sampling)return what+" · warte auf laufende Messung";
        if(now<due)return what+" · "+phase+" · "+((due-now+999)/1000)+" s";
        return what+" · "+(running!=0?"wird gelesen …":"vorgemerkt");
    }
    synchronized void progress(Result r,long now){
        if(r.waitStage==0||running==0)return;
        phase=r.waitStage==1?"Messpause":r.waitStage==2?"Busruhe":"Freies Zeitfenster";
        due=now+r.waitSeconds*1000L;
    }
    synchronized String finish(int cmd,Result r,long now){
        if(running==0)return null;
        if((r.readError==0x81||r.readError==0x82)&&retries==0&&now+21000<expires){
            retries++;pending|=running;running=0;due=now+21000;
            phase="Erneuter Versuch";return null;
        }
        result+=cmd==HOURS?"Betriebsstunden\n":"Fehlerspeicher\n";
        result+=Diagnostics.describe(cmd,r);
        if(r.extraFaults!=null){
            Result faults=new Result(r.code,r.target,r.duration,r.reason,r.left);
            faults.diagnostic=r.extraFaults;
            result+="\n\nFehlerspeicher\n"+Diagnostics.describe(ERRORS,faults);
        }else if(running==BOTH&&r.readError==0){
            // Heater started before the idle group: continue with a separate safe read.
            pending|=FAULTS;
        }
        running=0;retries=0;
        pauseUntil=now+20000;
        if(pending!=0&&r.readError==0){
            result+="\n\n";due=pauseUntil;phase="Messpause";return null;
        }
        if(r.readError!=0&&selected==BOTH&&cmd==HOURS)
            result+="\nKeine vollständige gemeinsame Diagnose.";
        String text=result;
        reset();pauseUntil=now+20000;
        return text;
    }
}
