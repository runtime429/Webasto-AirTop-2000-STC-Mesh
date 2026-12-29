package de.vito.fernwaerme;

// Only the current process retains the last failure. No address, PIN or proof.
final class DfuStatus {
    private DfuStatus(){}
    static boolean serviceError(int code){
        return code==0x1005||code==0x1006; // Nordic discovery not started / service not found
    }
    static String describe(boolean receiver,int revision,String phase,int percent,int code,int type,String msg){
        String source;
        switch(type){
            case 1:source="Bluetooth-Verbindung";break;
            case 2:source="GATT";break;
            case 3:source="Bootloader";break;
            default:source="DFU";
        }
        String advice=receiver&&type==0&&code==4102?
            "Android findet die DFU-Merkmale nicht. Diensteliste prüfen. Bei LoRa-Antwort das T114-Update regulär starten. Sonst USB am Prüfstand verwenden.":
            type==0&&serviceError(code)?
            "Bluetooth-Dienste prüfen. Im Bootloader „Abgebrochenes Update wiederholen“ wählen.":
            "Falls das Gerät im Bootloader bleibt, Update wiederholen oder USB am Prüfstand verwenden.";
        return (receiver?"T114":"XIAO")+" · R"+revision+" · DFU-Fehler "+code+"\n"+
            phase+" · "+(percent<0?"Noch keine Prozentmeldung":"Zuletzt "+percent+" %")+"\n"+
            source+" (Typ "+type+")"+(msg==null||msg.isEmpty()?"":" · "+msg)+"\n"+advice;
    }
}
