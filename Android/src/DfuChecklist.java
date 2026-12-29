package de.vito.fernwaerme;

import java.util.UUID;

// Last observations for this process only. No address, PIN, or session key.
final class DfuChecklist {
    static final UUID SERVICE=id("1530"), CONTROL=id("1531"), DATA=id("1532");
    static final UUID CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static UUID id(String n){return UUID.fromString("0000"+n+"-1212-efde-1523-785feabcd123");}
    private Boolean normal,auth,advert,dfu,ctrl,notify,packet,oldProfile;
    private boolean repeated,scanFailed;
    private static String mark(Boolean b){return b==null?"offen":b?"gefunden":"fehlt";}
    static boolean matches(String expected,String actual,boolean bonded,long since,long received,
                           String name,boolean legacy,boolean application){
        return expected!=null&&expected.equalsIgnoreCase(actual)&&bonded&&received>=since&&
            "T114_DFU".equals(name)&&legacy&&!application;
    }
    static boolean retry(boolean receiver,int code,int type,int percent,boolean used){
        return receiver&&!used&&code==4102&&type==0&&percent<0;
    }
    synchronized void reset(){
        normal=auth=advert=dfu=ctrl=notify=packet=oldProfile=null;
        repeated=scanFailed=false;
    }
    synchronized void application(boolean service,boolean control){normal=service;auth=control;}
    synchronized void scanning(boolean again){repeated=again;advert=null;scanFailed=false;}
    synchronized void result(boolean found,boolean failed){advert=failed?null:found;scanFailed=failed;}
    synchronized void discovery(boolean app,boolean service,boolean control,boolean cccd,boolean data){
        oldProfile=app;dfu=service;ctrl=control;notify=cccd;packet=data;
    }
    synchronized String display(){
        return "T114 · Letzte Prüfung je Phase"+(repeated?" · 2. Suche":"")+
            "\nBetrieb · Webasto "+mark(normal)+" · Freigabe "+mark(auth)+
            "\nBootloader · T114_DFU "+(scanFailed?"Scan fehlgeschlagen":mark(advert))+
            "\nDFU-Dienst (1530) · "+mark(dfu)+
            "\nSteuerung (1531) · "+mark(ctrl)+
            "\nBenachrichtigungen (2902) · "+mark(notify)+
            "\nDaten (1532) · "+mark(packet)+
            (Boolean.TRUE.equals(oldProfile)&&Boolean.FALSE.equals(dfu)?
                "\nAndroid meldet noch den Webasto-Dienst. Ein alter Dienste-Cache ist möglich.":"")+
            "\nOffen = noch nicht geprüft. Die Phasen laufen nacheinander.";
    }
}
