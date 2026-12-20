package de.vito.fernwaerme;

import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import android.widget.Toast;
import java.io.*;

public final class UsbFlasher extends Service {
    private static final String PERMIT="de.vito.fernwaerme.DFU_USB";
    private static final int NOTICE=38;
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static boolean requesting;
    private boolean started;
    private String label;
    private NotificationManager notifications;

    private static UsbDevice find(UsbManager usb){
        UsbDevice found=null;
        for(UsbDevice d:usb.getDeviceList().values()){
            int v=d.getVendorId(),p=d.getProductId();
            if((v==0x239a&&p==0x0071)||(v==0x2886&&p==0x0045)){
                if(found!=null)return null;
                found=d;
            }
        }
        return found;
    }
    private static int role(UsbDevice d){
        return d==null?0:SerialDfu.model(d.getVendorId(),d.getProductId(),d.getProductName());
    }
    static boolean attached(UsbManager usb){return usb!=null&&find(usb)!=null;}
    private static void note(Home h,String text){
        Toast.makeText(h,text,Toast.LENGTH_LONG).show();
    }
    static void ask(Home h,UpdateBundle chosen){
        if(requesting||chosen==null||!UpdateFlow.usbAllowed(chosen))return;
        UsbManager usb=h.getSystemService(UsbManager.class);
        UsbDevice device=find(usb);
        if(device==null){
            new AlertDialog.Builder(h).setTitle("USB-Bootloader starten")
                .setMessage("Heizung und Nachlauf vollständig beenden. Am Prüfstand nur ein Board per USB-Datenkabel anschließen. Am Board zweimal kurz Reset drücken. Bei XIAO und T114 ist der Meshtastic-Bootloader 2.6.3 vorgesehen.")
                .setNegativeButton("Schließen",null).setPositiveButton("Erneut suchen",(d,w)->ask(h,chosen)).show();
            return;
        }
        if(usb.hasPermission(device)){confirm(h,chosen,device);return;}
        requesting=true;
        BroadcastReceiver callback=new BroadcastReceiver(){
            boolean done;
            @Override public void onReceive(Context c,Intent i){
                if(done)return;
                done=true;requesting=false;
                try{c.unregisterReceiver(this);}catch(IllegalArgumentException ignored){}
                if(h.isFinishing()||h.isDestroyed())return;
                UsbDevice live=find(usb);
                if(live==null||live.getDeviceId()!=device.getDeviceId()||!usb.hasPermission(live)){
                    note(h,"USB-Freigabe fehlt oder Gerät gewechselt");return;
                }
                confirm(h,chosen,live);
            }
        };
        Context app=h.getApplicationContext();
        IntentFilter filter=new IntentFilter(PERMIT);
        try{
            if(Build.VERSION.SDK_INT>=33)app.registerReceiver(callback,filter,Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(callback,filter);
            PendingIntent permission=PendingIntent.getBroadcast(h,98,new Intent(PERMIT).setPackage(h.getPackageName()),
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            usb.requestPermission(device,permission);
            ui.postDelayed(()->callback.onReceive(app,null),60000);
        }catch(RuntimeException e){callback.onReceive(app,null);}
    }
    private static void confirm(Home h,UpdateBundle chosen,UsbDevice d){
        int model=role(d);
        if(model==0){note(h,"USB-Modell nicht eindeutig erkannt");return;}
        String name=model==2?"T114 · Fahrzeugfirmware":"XIAO · Sender";
        new AlertDialog.Builder(h).setTitle(name+" · R"+chosen.revision)
            .setMessage("Erkannt über USB · "+d.getProductName()+"\n\nNur am Prüfstand installieren. Heizung und Nachlauf müssen beendet sein. Das Board muss vom Fahrzeug getrennt sein. Die bisherige Version ist im Bootloader nicht lesbar. Nicht auf eine ältere Version zurückgehen.\n\nKabel und Stromversorgung bis zum Neustart angeschlossen lassen.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Über USB installieren",(dialog,id)->{
                UsbManager manager=h.getSystemService(UsbManager.class);
                UsbDevice live=find(manager);
                if(role(live)!=model||live.getDeviceId()!=d.getDeviceId()||!manager.hasPermission(live)||
                    !UpdateFlow.reserveUsb(chosen,model==2)){
                    note(h,"Gerät oder Betriebszustand geändert. Bitte erneut prüfen.");return;
                }
                try{
                    h.startForegroundService(new Intent(h,UsbFlasher.class).putExtra("id",d.getDeviceId())
                        .putExtra("model",model).putExtra("revision",chosen.revision));
                }catch(RuntimeException e){UpdateFlow.usbEnd("USB-Dienst konnte nicht starten");}
            }).show();
    }
    private Notification notification(String text,int progress){
        PendingIntent open=PendingIntent.getActivity(this,98,new Intent(this,Home.class),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,"usb-dfu").setSmallIcon(R.drawable.heat)
            .setContentTitle(label).setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100,Math.max(progress,0),progress<0).setContentIntent(open).build();
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(started)return START_NOT_STICKY;
        started=true;
        int model=i.getIntExtra("model",0),revision=i.getIntExtra("revision",0);
        label=(model==2?"T114":"XIAO")+" · R"+revision;
        notifications=getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("usb-dfu","USB-Firmware",NotificationManager.IMPORTANCE_LOW));
        try{startForeground(NOTICE,notification("USB wird geprüft",-1));}
        catch(RuntimeException e){finish("USB-Freigabe prüfen");return START_NOT_STICKY;}
        new Thread(()->transfer(model,revision,i.getIntExtra("id",-1)),"AirTop-USB").start();
        return START_NOT_STICKY;
    }
    private void finish(String text){
        UpdateFlow.usbEnd(text);
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    private void transfer(int model,int revision,int id){
        PowerManager.WakeLock lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AirTop:DFU");
        String result=label+" · USB unterbrochen. Board im Bootloader erneut per USB installieren.";
        try{
            lock.acquire(300000L);
            UsbManager usb=getSystemService(UsbManager.class);
            UpdateBundle chosen=UpdateFlow.usbBundle();
            if(chosen==null||chosen.revision!=revision||model<1||model>2)throw new IOException();
            SerialDfu dfu=new SerialDfu(chosen,model==2);
            UsbDevice d=find(usb);
            if(role(d)!=model||d.getDeviceId()!=id||!usb.hasPermission(d))throw new IOException();
            try(Port port=new Port(usb,d)){
                port.pause(400);
                dfu.install(port);
                port.status("Neustart abwarten",100);
            }
            result=label+" · Übertragen. Neustart und Version nach dem Verbinden prüfen.";
            for(int n=0;n<40;n++){
                Thread.sleep(500);
                for(UsbDevice next:usb.getDeviceList().values()){
                    boolean match=model==1?Cdc.candidate(next):next.getVendorId()==0x239a&&next.getProductId()==0x4405;
                    if(match&&find(usb)==null){
                        result=label+" · USB-Neustart erkannt. Version nach dem Verbinden prüfen.";
                        n=40;break;
                    }
                }
            }
        }catch(Exception e){
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
        }finally{
            if(lock.isHeld())lock.release();
            String message=result;
            ui.post(()->finish(message));
        }
    }
    private final class Port implements SerialDfu.Port,AutoCloseable {
        private final UsbDeviceConnection conn;
        private UsbEndpoint in,out;
        Port(UsbManager usb,UsbDevice device)throws IOException{
            UsbInterface control=null,data=null;
            for(int n=0;n<device.getInterfaceCount();n++){
                UsbInterface f=device.getInterface(n);
                if(f.getInterfaceClass()==2)control=f;
                if(f.getInterfaceClass()==10)data=f;
            }
            if(control==null||data==null)throw new IOException();
            for(int i=0;i<data.getEndpointCount();i++){
                UsbEndpoint e=data.getEndpoint(i);
                if(e.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK)continue;
                if(e.getDirection()==UsbConstants.USB_DIR_IN)in=e;else out=e;
            }
            conn=usb.openDevice(device);
            if(conn==null)throw new IOException();
            try{
                byte[] baud={0,(byte)194,1,0,0,0,8};
                if(in==null||out==null||!conn.claimInterface(control,true)||!conn.claimInterface(data,true)||
                    conn.controlTransfer(33,32,0,control.getId(),baud,7,1000)!=7||
                    conn.controlTransfer(33,34,3,control.getId(),null,0,1000)<0)throw new IOException();
            }catch(IOException|RuntimeException e){close();throw e;}
        }
        public void close(){conn.close();}
        public void write(byte[] packet)throws IOException{
            if(conn.bulkTransfer(out,packet,packet.length,3000)!=packet.length)throw new IOException();
        }
        public int read(byte[] b)throws IOException{
            int n=conn.bulkTransfer(in,b,b.length,3000);
            if(n<=0)throw new IOException();
            return n;
        }
        public void pause(int ms)throws InterruptedException{Thread.sleep(ms);}
        public void status(String text,int percent){
            UpdateFlow.usbProgress(label+" · "+text+" "+percent+" %",percent);
            try{notifications.notify(NOTICE,notification(text,percent));}catch(RuntimeException ignored){}
        }
    }
}
