package de.vito.fernwaerme;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import java.util.*;

final class Pairing {
    private final Home home;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private ScanCallback scan;
    private BluetoothLeScanner scanner;
    private AlertDialog prompt;
    private BluetoothDevice candidate;
    private String pin;
    private boolean running;
    private boolean seen;
    private long started;
    private int prior;
    private final Runnable timeout=()->cancel("Zeit abgelaufen. USB-Kopplung erneut starten.");
    Pairing(Home h){home=h;}
    private BluetoothAdapter adapter(){
        BluetoothManager m=home.getSystemService(BluetoothManager.class);
        return m==null?null:m.getAdapter();
    }
    private void say(String text){Toast.makeText(home,text,Toast.LENGTH_LONG).show();}
    private boolean permissions(boolean pair){
        List<String> need=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31){
            need.add("android.permission.BLUETOOTH_CONNECT");
            if(pair)need.add("android.permission.BLUETOOTH_SCAN");
        }else if(pair)need.add("android.permission.ACCESS_FINE_LOCATION");
        need.removeIf(k->home.checkSelfPermission(k)==PackageManager.PERMISSION_GRANTED);
        if(need.isEmpty())return true;
        home.requestPermissions(need.toArray(new String[0]),pair?44:43);return false;
    }
    void connect(){
        if(!permissions(false))return;
        try{
            BluetoothAdapter a=adapter();
            if(a==null||!a.isEnabled()){say("Bluetooth einschalten");return;}
            String saved=home.getSharedPreferences("peer",0).getString("address","");
            BluetoothDevice found=null;
            for(BluetoothDevice d:a.getBondedDevices()){
                if(!saved.isEmpty()?saved.equals(d.getAddress()):Local.NAME.equals(d.getName())){
                    if(found!=null){say("Mehrere Sender gefunden. Über USB auswählen.");return;}
                    found=d;
                }
            }
            if(found==null){say("Zuerst über USB verbinden und Bluetooth einrichten");return;}
            home.startForegroundService(new Intent(home,Session.class).putExtra("ble",found.getAddress()).putExtra("task",home.getTaskId()));
        }catch(RuntimeException e){say("Bluetooth-Verbindung nicht möglich");}
    }
    void start(){
        Session s=Session.current;
        if(running||s==null||s.wireless||!s.ready||s.local==null||!permissions(true))return;
        Local.State info=s.local;
        if(info.paired==15){say("Alle vier Plätze belegt. Zuerst eine Kopplung entfernen.");return;}
        try{
            BluetoothAdapter a=adapter();
            if(a==null||!a.isEnabled()){say("Bluetooth einschalten");return;}
            for(BluetoothDevice d:a.getBondedDevices())if(info.mac.equals(d.getAddress())){
                say("Android kennt diesen Sender bereits. Zum erneuten Koppeln zuerst in den Bluetooth-Einstellungen entkoppeln.");return;
            }
            scanner=a.getBluetoothLeScanner();
            if(scanner==null){say("Bluetooth-Suche nicht verfügbar");return;}
            running=true;prior=info.paired;
            scan=new ScanCallback(){
                public void onScanFailed(int code){if(scan==this)cancel("Bluetooth-Suche fehlgeschlagen");}
                public void onScanResult(int type,ScanResult r){
                    if(scan!=this||!running||!info.mac.equals(r.getDevice().getAddress()))return;
                    stopScan();
                    if(Session.current!=s||s.wireless||Session.screen!=home){cancel("USB-Einrichtung beendet");return;}
                    candidate=r.getDevice();
                    pin=Integer.toString(100000+Wire.rng.nextInt(900000));
                    started=SystemClock.elapsedRealtime();
                    s.manage(Local.arm(pin));
                    ui.removeCallbacks(timeout);ui.postDelayed(timeout,90000);
                }
            };
            scanner.startScan(Collections.singletonList(new ScanFilter.Builder().setDeviceAddress(info.mac).build()),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scan);
            ui.postDelayed(timeout,16000);say("Suche den angeschlossenen XIAO …");
        }catch(RuntimeException e){cancel("Bluetooth-Suche nicht möglich");}
    }
    void result(Session session,Local.State state){
        if(!running||candidate==null)return;
        if(session==null||!session.live||session.wireless){cancel("");return;}
        if(state==null)return;
        if(!seen&&state.op!=Local.ARM&&state.outcome!=1)return;
        if(state.outcome==1&&!seen){
            seen=true;
            if(home.isFinishing()||Session.screen!=home){cancel("");return;}
            prompt=new AlertDialog.Builder(home).setTitle("Einmalige PIN  ·  "+pin)
                .setMessage("PIN merken und im Android-Dialog für w447-webasto eingeben. USB bis zur Bestätigung angeschlossen lassen.")
                .setNegativeButton("Abbrechen",(d,w)->cancel(""))
                .setOnCancelListener(d->cancel(""))
                .setPositiveButton("Jetzt koppeln",(d,w)->{
                    if(!running||Session.current!=session||SystemClock.elapsedRealtime()-started>=90000){cancel("");return;}
                    try{if(!candidate.createBond())cancel("Android konnte die Kopplung nicht starten");}
                    catch(RuntimeException denied){cancel("Kopplung abgelehnt");}
                }).show();
        }else if(state.outcome==2&&state.mac.equals(candidate.getAddress())){
            try{
                if(candidate.getBondState()!=BluetoothDevice.BOND_BONDED)return;
                home.getSharedPreferences("peer",0).edit().putString("address",state.mac).apply();
                int newSlots=state.paired&~prior;
                String suffix=newSlots==0?"":" · Platz "+(Integer.numberOfTrailingZeros(newSlots)+1);
                done();say("Kopplung erfolgreich"+suffix+". Überwachung beenden und USB abziehen.");
            }catch(RuntimeException denied){cancel("Kopplung in Android prüfen");}
        }else if(state.outcome==4||state.outcome==3)cancel("Keine Kopplung. Bitte über USB erneut versuchen.");
    }
    private void stopScan(){
        ScanCallback old=scan;scan=null;
        if(old!=null)try{scanner.stopScan(old);}catch(RuntimeException ignored){}
    }
    private void done(){
        running=seen=false;pin=null;candidate=null;ui.removeCallbacks(timeout);
        stopScan();if(prompt!=null)prompt.dismiss();prompt=null;
    }
    void cancel(String reason){
        if(running&&Session.current!=null)Session.current.manage(Local.message(Local.CANCEL));
        done();if(!reason.isEmpty())say(reason);
    }
    void manage(){
        Session s=Session.current;
        if(s==null||s.wireless||s.local==null||running)return;
        Local.State at=s.local;
        String[] entries=new String[4];for(int i=0;i<4;i++)entries[i]=at.label(i);
        new AlertDialog.Builder(home).setTitle("Gekoppelte Smartphones").setItems(entries,(d,i)->{
            if(!at.has(i))return;
            new AlertDialog.Builder(home).setTitle("Platz "+(i+1)+" entfernen?")
                .setMessage(entries[i]+"\n\nFür eine erneute Kopplung danach auch in Android entkoppeln.")
                .setNegativeButton("Abbrechen",null).setPositiveButton("Entfernen",(dialog,w)->{
                    if(Session.current==s&&s.ready&&!s.wireless)s.manage(at.forget(i));
                }).show();
        }).setNegativeButton("Schließen",null).show();
    }
}
