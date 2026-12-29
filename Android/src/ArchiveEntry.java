package de.vito.fernwaerme;

import java.nio.ByteBuffer;
import java.util.Locale;

// The binary archive carries sanitized metadata only, never BLE credentials.
final class ArchiveEntry {
    private static long u32(ByteBuffer b,int at){return b.getInt(at)&0xffffffffL;}
    static String name(String[] list,int n){return n<list.length?list[n]:"Code "+n;}
    static boolean direct(ByteBuffer b){return b.get(33)==4;}
    static boolean event(ByteBuffer b){return direct(b)&&b.get(34)==0;}
    static String type(ByteBuffer b,boolean rx){
        if(event(b))return "BT Ereignis";
        return (direct(b)?"BT ":"LoRa ")+(rx?"RX":"TX");
    }
    static String power(ByteBuffer b,boolean rx){
        return !rx&&b.get(34)==Wire.SAMPLE&&b.get(35)==4&&b.get(40)==2&&b.getShort(55)!=0?
            Integer.toString(b.getShort(49)&65535):"";
    }
    static String fields(ByteBuffer b,boolean rx){
        boolean ble=direct(b);
        if(event(b)){
            int id=b.get(35)&255,code=b.get(36)&255;
            String[] events={"–","Verbunden","Getrennt","Kopplung","Verschlüsselung","PIN angefordert"};
            String status=id==1?"":id==2?String.format(Locale.ROOT,"HCI 0x%02X",code):
                id==3?(code==0?"Erfolgreich":String.format(Locale.ROOT,"Fehler 0x%02X",code)):
                code==1?"Bestätigt":"Abgelehnt";
            return String.join(";","T114",name(events,id),"",status,"","","","","","","","","","");
        }
        String direction=ble?(rx?"Handy > T114":"T114 > Handy"):(rx?"XIAO > T114":"T114 > XIAO");
        String[] commands={"–","Heizen","Stopp","Status","Messwerte","Anpassen","Info","Startmeldung","Update","BT ein","BT aus","Betriebsstunden","Fehlerspeicher","Aufnahme ein","Aufnahme aus"};
        String[] phases={"–","Anfrage","Rückfrage","Bestätigung","Ergebnis"};
        String[] outcomes={"Ausstehend","Angenommen","Gestoppt","Beschäftigt","Fehler","Inaktiv","Aktiv","Unklar","Nachlauf"};
        int cmd=b.get(34)&255,phase=b.get(35)&255;
        boolean measurement=b.get(40)!=0&&b.getShort(55)!=0;
        return String.join(";",direction,name(commands,cmd),name(phases,phase),
            phase==4?name(outcomes,b.get(36)&255):"",Long.toString(u32(b,45)),
            !ble&&rx?Short.toString(b.getShort(49)):"",!ble&&rx?Float.toString(b.getShort(51)/4f):"",
            cmd==1||cmd==5?Integer.toString(b.get(37)&255):"",cmd==1||cmd==5?Integer.toString(b.get(38)&255):"",
            phase==4?Long.toString(u32(b,41)):"",measurement?Integer.toString((b.get(53)&255)-50):"",
            measurement?Integer.toString(b.getShort(55)&65535):"",measurement?Integer.toString(b.get(54)&255):"",
            b.get(40)!=0&&!measurement?Integer.toString(b.get(54)&255):"");
    }
}
