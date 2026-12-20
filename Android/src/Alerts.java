package de.vito.fernwaerme;

// Only transition flags survive between packets. Never persist readings.
final class Alerts {
    private boolean low, reached, lost, active;
    private int reason, previous=-1, target;
    String timeout(){
        if(lost)return "";
        lost=true;
        return "LoRa · keine Funkbestätigung. Heizstatus unbekannt";
    }
    static String label(int c){
        return new String[]{"Warte auf Antwort","Heizbefehl bestätigt","Stopp bestätigt","Belegt oder im Übergang",
            "Befehl fehlgeschlagen","Kein eigener Fernstart","Fernstart aktiv","Abschaltung unbestätigt","Startsperre"}[c];
    }
    String update(Wire.Result r) {
        StringBuilder text=new StringBuilder();
        if(lost) add(text,"Funkkontakt wiederhergestellt");
        lost=false;
        if(r.code==1||r.code==2||((r.code==7||r.code==4)&&previous!=r.code)) add(text,label(r.code));
        if(r.reason!=0 && r.reason!=reason){
            add(text,new String[]{"","MultiControl-Befehl erkannt","W-Bus-Fehler","Heizzeit abgelaufen",
                "Fernstart gestoppt","Start nicht bestätigt"}[r.reason]);
        } else if(active && (r.code==5||r.code==8) && r.reason==0) add(text,"Eigener Fernstart beendet");
        if(r.code==6&&!active)add(text,"Fernstart aktiv");
        previous=r.code;
        if(r.code!=3){
            reason=r.reason;active=r.active();
            if(!active||target!=r.target){low=reached=false;}
            target=r.target;
        }
        if(r.active()&&r.mv>0){
            if(r.mv<11500&&!low){low=true;add(text,"Spannung am Heizgerät niedrig");}
            if(r.mv>=11800)low=false;
            if(r.temp>=r.target&&!reached){reached=true;add(text,"Fühlertemperatur erreicht Sollwert");}
            if(r.temp<r.target-1)reached=false;
        }
        return text.toString();
    }
    static void add(StringBuilder b,String s){if(b.length()>0)b.append(" · ");b.append(s);}
}
