package de.vito.fernwaerme;

import static de.vito.fernwaerme.Wire.*;

// Local setup only. Never queued with radio, pairing or heater commands.
final class SenderHandshake {
    private enum Phase { PROBE, CONFIG, PROFILE, DONE }
    private final boolean usb;
    private Phase phase;
    private long next, progress;
    private int nonce, sender;
    private boolean profileRequested;

    SenderHandshake(boolean usb,long now){
        this.usb=usb;
        phase=usb?Phase.PROBE:Phase.CONFIG;
        progress=next=now;
    }

    // Only the very first USB open has this budget. A previously working
    // connection already has a separate recovery deadline.
    static final class Opening {
        private int attempts;
        private long until;
        boolean begin(long now){
            if(attempts==0)until=now+30000;
            if(attempts>=3||now>=until)return false;
            attempts++;
            return true;
        }
        boolean retry(long now){return attempts<3&&now+650<until;}
        boolean expired(long now){return now>=until;}
    }

    byte[] request(long now){
        if(phase==Phase.DONE||now<next)return null;
        if(phase==Phase.CONFIG){
            sender=0;
            nonce=id();
            next=usb?now+3200:Long.MAX_VALUE;
            return new PB().u(3,nonce).toByteArray();
        }
        profileRequested=phase==Phase.PROFILE;
        next=usb?now+900:Long.MAX_VALUE;
        return Local.message(Local.GET);
    }

    boolean profile(int op,long now){
        if(op!=Local.GET)return false;
        if(phase==Phase.PROBE){
            phase=Phase.CONFIG;
            progress=next=now;
        }else if(phase==Phase.PROFILE&&profileRequested){
            phase=Phase.DONE;
            return true;
        }
        return false;
    }

    void config(Fields f,long now){
        if(phase!=Phase.CONFIG||nonce==0)return;
        if(f.n[7]!=0){
            if(f.n[7]!=nonce)return;
            if(sender==0||sender==-1){
                if(usb)next=now+300;
                return;
            }
            phase=Phase.PROFILE;
            progress=next=now;
            return;
        }
        if(f.bytes[3]!=null)sender=new Fields(f.bytes[3]).n[1];
        // Don't restart a configuration stream while it is making progress.
        if(usb&&sender!=0&&(f.bytes[3]!=null||f.bytes[4]!=null||f.bytes[5]!=null||
                f.bytes[8]!=null||f.bytes[9]!=null||f.bytes[10]!=null)){
            progress=now;
            next=now+3200;
        }
    }

    int sender(){return sender;}
    boolean stalled(long now){return usb&&phase!=Phase.DONE&&now-progress>=8000;}
    String waiting(){
        return phase==Phase.PROBE?"XIAO antwortet nicht":
            phase==Phase.CONFIG?"Meshtastic-Konfiguration fehlt":"XIAO-Profil fehlt";
    }
}
