package de.vito.fernwaerme;

import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import android.widget.*;
import java.io.*;

final class UsbSetup {
    static boolean open;
    static void close(Home h){
        if(h.setup!=null){
            h.setup.closed=true;
            h.setup.box.dismiss();
            h.setup=null;
            open=false;
        }
    }
    private static final String PERMIT="de.vito.fernwaerme.PAIR_USB";
    private final Home home;
    private final UsbManager usb;
    private final AlertDialog box;
    private final TextView message;
    private final Button next;
    private int step;
    private NodePair x,t;
    private String pending;
    private volatile boolean closed;
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){
            if(closed||pending==null)return;
            UsbDevice d=usb.getDeviceList().get(pending);pending=null;
            if(d!=null&&usb.hasPermission(d))run(d);
            else failed("USB-Zugriff fehlt. Bitte erneut versuchen.");
        }
    };
    static void show(Home h){
        Session s=Session.current;
        if(open)return;
        if(UpdateFlow.running()||UpdateFlow.verifying()||(s!=null&&(s.direct()||s.active||s.busy||s.sampling))){
            h.showNotice("Bitte erst Heizung und laufende Vorgänge beenden.");return;
        }
        new AlertDialog.Builder(h).setTitle("Gerätepaar einrichten")
            .setMessage("Nur am Prüfstand mit abgetrennter Heizung und je einem Board am USB-Kabel. Die Überwachung pausiert. Bestehende Zuordnungen bleiben geschützt.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Einrichten",(d,w)->{
                Session now=Session.current;
                if(open||now!=s||UpdateFlow.running()||UpdateFlow.verifying()||
                    (now!=null&&(now.direct()||now.active||now.busy||now.sampling)))return;
                open=true;
                if(now!=null)now.end("USB-Einrichtung");
                h.setup=new UsbSetup(h);
            }).show();
    }
    private UsbSetup(Home h){
        home=h;usb=h.getSystemService(UsbManager.class);
        LinearLayout body=new LinearLayout(h);body.setOrientation(LinearLayout.VERTICAL);
        int p=h.dp(20);body.setPadding(p,p,p,p);
        message=new TextView(h);message.setTextSize(17);
        next=new Button(h);next.setAllCaps(false);
        body.addView(message);body.addView(next);
        box=new AlertDialog.Builder(h).setTitle("XIAO und T114 · USB").setView(body)
            .setNegativeButton("Schließen",null).create();
        IntentFilter filter=new IntentFilter(PERMIT);
        if(Build.VERSION.SDK_INT>=33)h.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else h.registerReceiver(receiver,filter);
        box.setOnDismissListener(d->{
            boolean resume=!closed&&step==4;
            closed=true;h.unregisterReceiver(receiver);
            if(h.setup==this){open=false;h.setup=null;}
            if(resume)DirectLease.remove(h);
            if(resume&&!h.isFinishing()&&!h.isDestroyed())h.useUsb(false);
        });
        next.setOnClickListener(v->choose());
        box.show();prompt();
    }
    private void prompt(){
        String[] notes={"1 · XIAO per USB anschließen und Identität lesen.",
            "2 · Jetzt nur den T114 anschließen und Identität lesen.",
            "3 · IDs prüfen. T114 angeschlossen lassen und feste Zuordnung bestätigen.",
            "4 · Denselben XIAO wieder anschließen und Gegenstelle speichern.",
            "Beide Geräte haben die Zuordnung bestätigt. XIAO angeschlossen lassen und schließen."};
        String[] labels={"XIAO lesen","T114 lesen","Paar bestätigen und T114 speichern","XIAO speichern","Fertig"};
        message.setText(notes[step]+(x==null?"":"\n\n"+x.label())+(t==null?"":"\n"+t.label()));
        next.setText(labels[step]);next.setEnabled(true);
    }
    private void failed(String reason){prompt();message.append("\n\n"+reason);}
    private void choose(){
        if(step==4){box.dismiss();return;}
        UsbDevice found=null;
        for(UsbDevice d:usb.getDeviceList().values()){
            if(!Cdc.candidate(d)&&!(d.getVendorId()==0x239a&&d.getProductId()==0x4405))continue;
            if(found!=null){failed("Nur ein Board anschließen.");return;}
            found=d;
        }
        if(found==null||Cdc.candidate(found)!=(step==0||step==3)){failed("Erwartetes Board fehlt.");return;}
        next.setEnabled(false);
        if(usb.hasPermission(found)){run(found);return;}
        pending=found.getDeviceName();
        usb.requestPermission(found,PendingIntent.getBroadcast(home,92,new Intent(PERMIT).setPackage(home.getPackageName()),
            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
    }
    private NodePair exchange(Cdc c,int role,byte[] cmd)throws IOException{
        if(closed)throw new IOException();
        c.send(cmd);
        byte[] buf=new byte[516];Wire.Decoder d=new Wire.Decoder();
        long deadline=SystemClock.elapsedRealtime()+6500;
        while(!closed&&SystemClock.elapsedRealtime()<deadline){
            int n=c.read(buf);
            for(int i=0;i<n;i++){
                byte[] b=d.push(buf[i]);
                if(b!=null&&b.length==80&&b[0]==0&&b[1]==87&&b[2]==52&&b[3]==cmd[3])
                    return new NodePair(b,role,cmd[3]);
            }
        }
        throw new IOException();
    }
    private void run(UsbDevice dev){
        final int index=step,role=(index==0||index==3)?1:2;
        new Thread(()->{
            try{
                NodePair result;
                try(Cdc c=new Cdc(usb,dev)){
                    NodePair actual=exchange(c,role,Local.message(7));
                    if(index==1){actual.request(x);}
                    if(index>=2){
                        NodePair expected=role==1?x:t, peer=role==1?t:x;
                        if(!actual.same(expected))throw new IllegalArgumentException("Board gewechselt. Ursprüngliches Gerät anschließen.");
                        byte[] write=actual.request(peer);
                        if(!actual.bound(peer)){
                            NodePair saved=exchange(c,role,write);
                            if(!saved.same(actual)||!saved.bound(peer))throw new IOException();
                        }
                        actual=exchange(c,role,Local.message(7));
                        if(!actual.same(expected)||!actual.bound(peer))throw new IOException();
                    }
                    result=actual;
                }
                home.runOnUiThread(()->{
                    if(closed)return;
                    if(role==1)x=result;else t=result;
                    step++;prompt();
                });
            }catch(Exception e){
                String why=e instanceof IllegalArgumentException?e.getMessage():"Keine Bestätigung. R9, USB-Freigabe und Kabel prüfen. Schritt erneut versuchen.";
                home.runOnUiThread(()->{if(!closed)failed(why);});
            }
        },"AirTop-USB").start();
    }
}
