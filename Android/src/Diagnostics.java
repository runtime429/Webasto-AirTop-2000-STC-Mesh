package de.vito.fernwaerme;

import java.util.Locale;

final class Diagnostics {
    // Air Top 2000 STC workshop manual 9037572A, §5.4. Hexadecimal WTT codes, not Fxx.
    static String label(int hex){
        switch(hex){
            case 0x00:return "Kein Fehler gemeldet";
            case 0x01:return "Fehler in der Steuerelektronik";
            case 0x02:return "Start ohne Flammenbildung";
            case 0x03:return "Flamme im Betrieb erloschen";
            case 0x04:return "Versorgungsspannung zu hoch";
            case 0x05:return "Flammensignal vor Brennbeginn";
            case 0x06:return "Heizgerät zu heiß";
            case 0x07:return "Heizgerät gesperrt";
            case 0x08:return "Kurzschluss an der Dosierpumpe";
            case 0x09:return "Gebläsemotor überlastet oder kurzgeschlossen";
            case 0x0a:case 0x19:return "Kurzschluss im Glühstiftkreis";
            case 0x11:return "Brennstofftyp falsch codiert";
            case 0x12:return "Kommunikation über W-Bus gestört";
            case 0x14:return "Kurzschluss am Temperaturfühler";
            case 0x15:return "Gebläse kann nicht drehen";
            case 0x17:return "Wärmetauscher erwärmt sich zu schnell";
            case 0x18:return "Störung am fahrzeugspezifischen Bus";
            case 0x1a:return "Kurzschluss im Flammensensorkreis";
            case 0x1b:return "Kurzschluss am Überhitzungsschutz";
            case 0x81:return "Prüfsumme der Werksdaten ungültig";
            case 0x82:return "Teststart fehlgeschlagen";
            case 0x83:return "Flammenverlust gezählt";
            case 0x84:return "Versorgungsspannung zu niedrig";
            case 0x88:return "Dosierpumpe · Leitung unterbrochen oder an Plus";
            case 0x89:return "Gebläse · Stromkreis unterbrochen";
            case 0x8a:case 0x99:return "Glühstiftkreis unterbrochen";
            case 0x91:return "Steuergerät neutral codiert oder gesperrt";
            case 0x92:return "W-Bus · Betriebsbefehl nicht erneuert";
            case 0x94:return "Leitung des Temperaturfühlers unterbrochen";
            case 0x97:return "Temperaturanstieg zu gering";
            case 0x9a:return "Flammensensorkreis unterbrochen";
            case 0x9b:return "Leitung des Sollwertgebers unterbrochen";
            case 0xab:return "Überhitzungsschutz · Leitung unterbrochen";
            default:return "Code für diese Variante nicht zugeordnet";
        }
    }
    static boolean valid(int cmd,byte[] b){
        if(b==null)return false;
        if(cmd==Wire.HOURS)return b.length==8&&(b[2]&255)<60&&(b[5]&255)<60;
        return cmd==Wire.ERRORS&&b.length>=1&&(b[0]&255)<=29&&b.length==1+2*(b[0]&255);
    }
    private static int u16(byte[] b,int at){return ((b[at]&255)<<8)|(b[at+1]&255);}
    static String describe(int cmd,Wire.Result r){
        byte[] b=r.diagnostic;
        if(b==null)return "Keine gültige Diagnoseantwort. "+Monitoring.readFailure(r.readError)+
            (r.readError==0x81||r.readError==0x82?" · Nach 20 Sekunden erneut versuchen.":"");
        if(!valid(cmd,b))return "Unbekanntes Antwortformat";
        if(cmd==Wire.HOURS)return String.format(Locale.GERMANY,
            "Betriebszeit   %d h %02d min\nArbeitszeit   %d h %02d min\nStarts   %d",
            u16(b,3),b[5],u16(b,0),b[2],u16(b,6));
        if(b[0]==0)return "Die Heizung meldet einen leeren Fehlerspeicher.";
        StringBuilder text=new StringBuilder("Gespeicherte Einträge · WTT (Hex)");
        for(int i=1;i<b.length;i+=2){
            int code=b[i]&255;
            text.append(String.format(Locale.GERMANY,"\n\n0x%02X    %s\nHäufigkeit   %d",code,label(code),1+(b[i+1]&255)));
        }
        return text.toString();
    }
}
