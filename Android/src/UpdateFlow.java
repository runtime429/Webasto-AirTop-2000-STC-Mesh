package de.vito.fernwaerme;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import no.nordicsemi.android.dfu.*;

final class UpdateFlow {
    static final UUID SERVICE=UUID.fromString("197a4470-6e9a-471d-81ab-0f50fd268a20");
    static final UUID CONTROL=UUID.fromString("197a4471-6e9a-471d-81ab-0f50fd268a20");
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static volatile String status="Firmwarepaket wird geprüft";
    private static volatile int stage; // 1 release, 2 direct link, 3 DFU, 4 version check
    private static volatile boolean receiver,importing;
    private static volatile int percent=-1,epoch;
    private static Context app;
    private static File payload;
    private static int target;
    private static volatile UpdateBundle bundle;
    private static DfuProgressListenerAdapter listener;
    private static volatile String displayPin="",lastFailure="";
    static boolean running(){return stage!=0&&stage!=4;}
    static boolean usbRunning(){return stage==5;}
    static boolean usbAllowed(UpdateBundle candidate){
        Session s=Session.current;
        if(stage!=0||importing||candidate==null||candidate!=bundle||UsbSetup.open)return false;
        return s==null||(!s.active&&!s.busy&&!s.sampling&&!s.direct());
    }
    static synchronized boolean reserveUsb(UpdateBundle candidate,boolean t){
        if(!usbAllowed(candidate))return false;
        Session s=Session.current;
        if(s!=null&&UpdateBundle.revision(t?s.remote:s.local==null?null:s.local.version)>candidate.revision)return false;
        ++epoch;receiver=t;target=candidate.revision;percent=-1;stage=5;
        state("USB-Verbindung wird vorbereitet …");
        if(s!=null)s.end("USB-Update");
        return true;
    }
    static UpdateBundle usbBundle(){return usbRunning()?bundle:null;}
    static void usbProgress(String text,int n){if(usbRunning()){state(text);percent=n;}}
    static void usbEnd(String text){if(usbRunning())complete(text);}
    static boolean verifying(){return stage==4;}
    static boolean senderTransfer(){return !receiver&&(stage==2||stage==3);}
    static boolean isSender(){return !receiver;}
    static SharedPreferences prefs(){return app.getSharedPreferences("firmware",0);}
    static void state(String note){status=note;}
    static void fail(String text){
        int instance=epoch;
        ui.post(()->{if(instance==epoch&&!usbRunning())complete(text);});
    }
    private static synchronized void complete(String text){
        ++epoch;
        displayPin="";percent=-1;stage=0;status=text;
        if(listener!=null){DfuServiceListenerHelper.unregisterProgressListener(app,listener);listener=null;}
        Home home=Session.screen;
        if(home!=null){home.render(null);Toast.makeText(home,text,Toast.LENGTH_LONG).show();}
    }
    static void confirm(String version){
        if(!verifying()||UpdateBundle.revision(version)<0)return;
        final boolean ok=UpdateBundle.revision(version)==target;
        final int instance=epoch;
        ui.post(()->{
            if(!verifying()||epoch!=instance)return;
            if(ok)prefs().edit().remove("retry").apply();
            complete(ok?(receiver?"T114 über LoRa":"XIAO über Bluetooth")+" bestätigt · "+version:
                "Versionsprüfung fehlgeschlagen · "+version);
        });
    }
    static void timeout(int ms,int expected,String message){
        final int instance=epoch;
        ui.postDelayed(()->{if(instance==epoch&&stage==expected)complete(message);},ms);
    }
    private static UpdateBundle decode(byte[] file)throws Exception {
        byte[] key=UpdateBundle.read(app.getAssets().open("update.der"),512);
        return new UpdateBundle(file,key,Math.max(9,prefs().getInt("revision",9)));
    }
    static void load(Home h,Uri uri){load(h,uri,false);}
    static synchronized void load(Home h,Uri uri,boolean online){
        if(importing||stage!=0)return;
        app=h.getApplicationContext();importing=true;
        new Thread(()->{
            try{
                File path=new File(app.getFilesDir(),"airtop-r9.ota");
                AppRelease.Catalog releases=online?AppRelease.catalog():null;
                if(online&&releases.firmware==null)throw new ReleaseDownload.Missing();
                byte[] raw=online?ReleaseDownload.fetch(releases.firmware,UpdateBundle.LIMIT):UpdateBundle.read(uri!=null?app.getContentResolver().openInputStream(uri):
                        path.exists()?new FileInputStream(path):app.getAssets().open("w447.ota"),UpdateBundle.LIMIT);
                UpdateBundle checked=decode(raw);
                if(online&&checked.revision!=releases.revision)throw new IOException();
                if(uri!=null||online){
                    File temp=new File(app.getFilesDir(),"airtop-r9.tmp");
                    try(FileOutputStream file=new FileOutputStream(temp)){file.write(raw);file.getFD().sync();}
                    if(!temp.renameTo(path))throw new IOException();
                    prefs().edit().putInt("revision",checked.revision).commit();
                    state("Signatur geprüft · Paket R"+checked.revision+" importiert");
                }
                bundle=checked;
                if(uri==null&&!online)state("Firmwarepaket R"+checked.revision+" · Signatur geprüft");
            }catch(ReleaseDownload.Missing e){state("Noch kein öffentliches Firmwarepaket verfügbar");}
             catch(FileNotFoundException e){state(uri==null&&!online?"Kein Firmwarepaket hinterlegt · separat importieren":"Datei nicht verfügbar");}
             catch(Exception e){state(online?"Abruf oder Prüfung fehlgeschlagen · bisheriges Paket bleibt erhalten":"Kein gültiges Updatepaket verfügbar");}
            finally{importing=false;}
        },"W447-package").start();
    }
    static void importUri(Home h,Uri uri){load(h,uri);show(h);}
    static void show(Home h){
        app=h.getApplicationContext();
        if(bundle==null&&!importing)load(h,null);
        int d=(int)(h.getResources().getDisplayMetrics().density*18);
        LinearLayout body=new LinearLayout(h);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(d,d/2,d,0);
        TextView versions=new TextView(h),message=new TextView(h),hint=new TextView(h);
        TextView detail=new TextView(h),services=new TextView(h);
        services.setTextSize(14);services.setTextColor(0xffcbdae7);
        services.setPadding(0,d/2,0,d/2);services.setTextIsSelectable(true);
        detail.setTextColor(0xffffce95);detail.setTextIsSelectable(true);
        versions.setTextSize(17);versions.setLineSpacing(d/3,1);versions.setTextColor(Color.WHITE);
        message.setTextSize(16);message.setTextColor(0xff9ad4ff);message.setPadding(0,d/2,0,d/2);
        hint.setTextSize(14);hint.setText("Für das Update am Fahrzeug bleiben. Beide Geräte mit Strom versorgen. Nur bei ausgeschalteter Heizung nach dem Nachlauf starten.");
        ProgressBar progress=new ProgressBar(h,null,android.R.attr.progressBarStyleHorizontal);
        Button apk=new Button(h),github=new Button(h),t=new Button(h),x=new Button(h),file=new Button(h),retry=new Button(h);
        Button usb=new Button(h);
        usb.setText("USB · Board erkennen und installieren");
        usb.setOnClickListener(v->UsbFlasher.ask(h,bundle));
        for(Button b:new Button[]{t,x,file,retry,github,apk,usb})b.setAllCaps(false);
        AppRelease.bind(h,apk);
        github.setText("Firmware auf GitHub prüfen");github.setOnClickListener(v->load(h,null,true));
        file.setText("Signierte Datei öffnen");retry.setText("Abgebrochenes Update wiederholen");
        for(View v:new View[]{versions,message,progress,detail,github,file,usb,t,x,retry,services,hint,apk})body.addView(v);
        ScrollView scroll=new ScrollView(h);scroll.addView(body);
        AlertDialog box=new AlertDialog.Builder(h).setTitle("Firmware & Updates").setView(scroll).setNegativeButton("Schließen",null).create();
        t.setOnClickListener(v->ask(h,true,false));x.setOnClickListener(v->ask(h,false,false));
        retry.setOnClickListener(v->ask(h,prefs().getBoolean("targetT",true),true));
        file.setOnClickListener(v->{box.dismiss();h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),82);});
        Runnable pulse=new Runnable(){
            public void run(){
                if(!box.isShowing()||h.isFinishing())return;
                Session s=Session.current;
                String tv=s==null?"–":s.remote,xv=s==null||s.local==null?"–":s.local.version;
                int r=bundle==null?0:bundle.revision;
                versions.setText("Empfänger   "+tv+"\nSender          "+xv+"\nUpdatepaket   "+(r==0?"–":"R"+r+"  ·  signiert"));
                message.setText(importing?"Paket wird geprüft …":status+displayPin);
                if(!lastFailure.contentEquals(detail.getText()))detail.setText(lastFailure);
                detail.setVisibility(lastFailure.isEmpty()?View.GONE:View.VISIBLE);
                String summary=T114Bootloader.checks.display();
                if(!summary.contentEquals(services.getText()))services.setText(summary);
                progress.setVisibility(stage!=0||importing?View.VISIBLE:View.GONE);
                progress.setIndeterminate(percent<0);if(percent>=0)progress.setProgress(percent);
                boolean idle=stage==0&&!importing&&r>0;
                int offered=AppRelease.availableFirmware;
                github.setText(offered>r?"Firmware R"+offered+" von GitHub laden":"Firmware auf GitHub prüfen");
                boolean ok=idle&&s!=null&&!s.direct()&&s.ready&&!s.busy&&!s.sampling&&!s.active;
                int tr=UpdateBundle.revision(tv),xr=UpdateBundle.revision(xv);
                usb.setEnabled(usbAllowed(bundle));
                boolean recording=s!=null&&s.radioRecording();
                t.setText(recording?"T114 · zuerst Aufnahme beenden":"Bluetooth · T114"+(tr==r?" R"+r+" erneut installieren":" aktualisieren"));
                x.setText("Bluetooth · XIAO"+(xr==r?" R"+r+" erneut installieren":" aktualisieren"));
                hint.setText("Nur bei beendeter Heizung und nach dem Nachlauf aktualisieren. Stromversorgung aufrechterhalten.\n\nUSB · Nur ein Board am Prüfstand anschließen und zweimal Reset drücken. Bei R8 beide Boards einzeln per USB aktualisieren, anschließend das Paar neu einrichten.\n\nBluetooth · Ab R9. Mit dem XIAO verbinden, für das Sender-Update per Bluetooth. Vor dem T114-Update Aufnahme beenden und unter „Bluetooth am T114“ auf „Deaktivieren“ tippen. Der Wechsel zu LoRa allein lässt die Freigabe bestehen.");
                t.setEnabled(ok&&!recording&&tr>=9&&tr<=r);x.setEnabled(ok&&s.wireless&&xr>=9&&xr<=r);
                file.setEnabled(stage==0&&!importing);github.setEnabled(stage==0&&!importing);
                retry.setVisibility(prefs().contains("retry")?View.VISIBLE:View.GONE);
                retry.setEnabled(idle&&(!prefs().getBoolean("targetT",true)||!recording)&&(s==null||!s.direct()&&!s.active&&!s.busy&&!s.sampling)&&prefs().getInt("release",-1)==r);
                ui.postDelayed(this,450);
            }
        };
        box.setOnDismissListener(dlg->ui.removeCallbacks(pulse));
        box.show();pulse.run();
    }
    static void ask(Home h,boolean t,boolean retry){
        String name=t?"T114":"XIAO";
        if(t&&Build.VERSION.SDK_INT<31&&h.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")!=0){
            h.requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION"},83);return;
        }
        if(Build.VERSION.SDK_INT>=31&&(h.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=0||
           h.checkSelfPermission("android.permission.BLUETOOTH_SCAN")!=0)){
            h.requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT","android.permission.BLUETOOTH_SCAN"},83);return;
        }
        final UpdateBundle chosen=bundle;
        if(chosen==null)return;
        new AlertDialog.Builder(h).setTitle(name+" · R"+chosen.revision+" installieren?")
           .setMessage((retry?"Nur fortfahren, wenn genau dieses Gerät noch im Bluetooth-Bootloader wartet. ":"")+
           "Heizung und Nachlauf müssen beendet sein. Während der Übertragung ist die Fernbedienung nicht verfügbar. Stromversorgung aufrechterhalten.")
           .setNegativeButton("Abbrechen",null).setPositiveButton("Installieren",(dlg,id)->begin(h,t,retry,chosen)).show();
    }
    private static void begin(Home h,boolean t,boolean retry,UpdateBundle chosen){
        if(stage!=0||importing||chosen!=bundle)return;
        Session s=Session.current;
        if(t&&s!=null&&s.radioRecording()){state("T114 · zuerst Aufnahme beenden");return;}
        if((!retry&&s==null)||(s!=null&&(s.direct()||s.active||s.busy||s.sampling)))return;
        if(!retry){
            int r=UpdateBundle.revision(t?s.remote:s.local==null?null:s.local.version);
            if(r<9||r>chosen.revision)return;
        }
        try{
            receiver=t;target=chosen.revision;percent=-1;lastFailure="";
            if(t)T114Bootloader.checks.reset();
            payload=new File(app.getFilesDir(),t?"t114.zip":"xiao.zip");
            try(FileOutputStream out=new FileOutputStream(payload)){out.write(chosen.image(t));}
            ++epoch;
            if(retry){
                if(prefs().getInt("release",-1)!=target||t!=prefs().getBoolean("targetT",!t))return;
                stage=2;
                launch(prefs().getString("retry",""),true);
                return;
            }
            stage=1;
            state(t?"T114 prüft Heizstatus und Busruhe …":"Heizstatus wird geprüft …");
            if(!s.maintenance(t)){complete("Verbindung und Heizstatus prüfen");return;}
            timeout(72000,1,"Freigabe abgelaufen");
        }catch(Exception e){complete("Paket konnte nicht geöffnet werden");}
    }
    static void sender(BleLink link)throws IOException{
        stage=2;state("XIAO wechselt in den Bootloader …");
        String address=link.ota();
        launch(address,false);
        SystemClock.sleep(2200);
    }
    static BluetoothDevice findReceiver(Context context,String address)throws Exception {
        BluetoothManager manager=context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        if(adapter==null||!adapter.isEnabled())throw new IOException();
        BluetoothLeScanner scanner=adapter.getBluetoothLeScanner();
        if(scanner==null)throw new IOException();
        BlockingQueue<BluetoothDevice> found=new LinkedBlockingQueue<>();
        ScanCallback callback=new ScanCallback(){
            @Override public void onScanResult(int event,ScanResult result){
                if(address.equalsIgnoreCase(result.getDevice().getAddress()))found.offer(result.getDevice());
            }
        };
        ScanFilter match=new ScanFilter.Builder().setDeviceAddress(address)
            .setServiceUuid(new ParcelUuid(SERVICE)).build();
        scanner.startScan(Collections.singletonList(match),
            new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback);
        try {
            BluetoothDevice device=found.poll(12,TimeUnit.SECONDS);
            if(device==null)throw new IOException();
            return device;
        } finally {scanner.stopScan(callback);}
    }
    static void receiver(Wire.Result reply){
        stage=2;state("Mit T114 verbinden …");
        final int instance=epoch;
        timeout(160000,2,"Bluetooth-Freigabe abgelaufen");
        new Thread(()->{
            BluetoothGatt g=null;
            try{
                BluetoothDevice d=findReceiver(app,reply.address);
                if(d.getBondState()!=BluetoothDevice.BOND_BONDED){
                    displayPin="\nEinmal-PIN für Android   "+reply.pin;
                    state("PIN merken und im Android-Kopplungsdialog eingeben.");
                    SystemClock.sleep(5500);
                    if(stage!=2||instance!=epoch)return;
                    if(d.getBondState()==BluetoothDevice.BOND_NONE&&!d.createBond())throw new IOException();
                    long until=SystemClock.elapsedRealtime()+85000;
                    while(d.getBondState()!=BluetoothDevice.BOND_BONDED){
                        if(SystemClock.elapsedRealtime()>=until||stage!=2||instance!=epoch)throw new IOException();
                        SystemClock.sleep(400);
                    }
                }
                displayPin="";state("Geschützte Verbindung zum T114 wird geprüft …");
                final BlockingQueue<Integer> q=new LinkedBlockingQueue<>();
                BluetoothGattCallback cb=new BluetoothGattCallback(){
                    public void onConnectionStateChange(BluetoothGatt b,int e,int n){
                        q.offer(e==0&&n==BluetoothProfile.STATE_CONNECTED?1:-1);
                    }
                    public void onServicesDiscovered(BluetoothGatt b,int e){q.offer(e==0?2:-2);}
                    public void onCharacteristicWrite(BluetoothGatt b,BluetoothGattCharacteristic c,int e){
                        q.offer(e==0&&CONTROL.equals(c.getUuid())?3:-3);
                    }
                };
                g=d.connectGatt(app,false,cb,BluetoothDevice.TRANSPORT_LE);
                if(g==null||!Integer.valueOf(1).equals(q.poll(18,TimeUnit.SECONDS)))throw new IOException();
                if(!g.discoverServices()||!Integer.valueOf(2).equals(q.poll(10,TimeUnit.SECONDS)))throw new IOException();
                T114Bootloader.application(g);
                BluetoothGattService svc=g.getService(SERVICE);
                BluetoothGattCharacteristic auth=svc==null?null:svc.getCharacteristic(CONTROL);
                if(auth==null||stage!=2||instance!=epoch)throw new IOException();
                byte[] command=new byte[16];
                System.arraycopy("W8!T".getBytes(StandardCharsets.US_ASCII),0,command,0,4);
                System.arraycopy(reply.proof,0,command,4,12);
                auth.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                auth.setValue(command);
                if(!g.writeCharacteristic(auth)||!Integer.valueOf(3).equals(q.poll(8,TimeUnit.SECONDS)))throw new IOException();
                if(!Integer.valueOf(-1).equals(q.poll(8,TimeUnit.SECONDS)))throw new IOException();
                g.close();g=null;
                if(stage==2&&instance==epoch)launch(reply.address,false);
            }catch(Exception e){
                if(epoch==instance)fail("T114 nicht bereit · Nähe, PIN und Busruhe prüfen");
            }finally{
                if(g!=null)try{g.disconnect();g.close();}catch(RuntimeException ignored){}
            }
        },"W447-release").start();
    }
    static boolean receiverDfu(){return stage==3&&receiver;}
    static void radioAnswered(Context context){
        if(stage!=0)return;
        SharedPreferences saved=context.getSharedPreferences("firmware",0);
        if(saved.contains("retry")&&saved.getBoolean("targetT",false))
            saved.edit().remove("retry").apply();
    }
    private static void launch(String address,boolean recovery){
        prefs().edit().putString("retry",address).putBoolean("targetT",receiver).putInt("release",target).commit();
        if(receiver)scanReceiver(address,false);
        else transfer(address,recovery?100:3500,false);
    }
    private static void scanReceiver(String address,boolean repeated){
        final int instance=epoch;
        T114Bootloader.checks.scanning(repeated);
        state(repeated?"4102 · prüfe T114_DFU erneut …":"Suche gekoppelten T114_DFU …");
        timeout(20000,2,"Bootloader-Suche abgelaufen");
        new Thread(()->{
            T114Bootloader.Scan scan;
            try{
                BluetoothAdapter adapter=app.getSystemService(BluetoothManager.class).getAdapter();
                scan=T114Bootloader.find(adapter,address);
            }catch(RuntimeException e){scan=T114Bootloader.Scan.FAILED;}
            final T114Bootloader.Scan result=scan;
            ui.post(()->{
                if(instance!=epoch||stage!=2)return;
                boolean failed=result==T114Bootloader.Scan.FAILED;
                T114Bootloader.checks.result(result==T114Bootloader.Scan.FOUND,failed);
                if(failed){complete("Bluetooth-Suche fehlgeschlagen · Berechtigung und Bluetooth prüfen");return;}
                if(result!=T114Bootloader.Scan.FOUND){
                    complete("T114_DFU nicht gefunden · bei LoRa-Antwort reguläres T114-Update wählen");
                    return;
                }
                transfer(address,900,repeated);
            });
        },"T114-DFU-Scan").start();
    }
    private static void transfer(String address,int delay,boolean repeated){
        final int instance=epoch;
        state(receiver?"T114_DFU gefunden · verbinde …":"Bootloader wird gesucht …");
        ui.postDelayed(()->{
            if(stage!=2||epoch!=instance)return;
            try{
                BluetoothDevice peer=app.getSystemService(BluetoothManager.class).getAdapter().getRemoteDevice(address);
                if(peer.getBondState()!=BluetoothDevice.BOND_BONDED)throw new IOException();
                stage=3;
                listener=new DfuProgressListenerAdapter(){
                    private String phase="Bootloader suchen";
                    private void phase(String step){
                        if(instance==epoch){phase=step;state((receiver?"T114":"XIAO")+" · "+step);}
                    }
                    @Override public void onDeviceConnecting(String a){phase("Bootloader verbinden");}
                    @Override public void onDeviceConnected(String a){phase("Bluetooth-Dienste prüfen");}
                    @Override public void onDfuProcessStarting(String a){phase("DFU vorbereiten");}
                    @Override public void onEnablingDfuMode(String a){phase("DFU-Modus aktivieren");}
                    @Override public void onDfuProcessStarted(String a){phase("Übertragung starten");}
                    @Override public void onProgressChanged(String a,int n,float speed,float avg,int current,int total){
                        if(epoch!=instance)return;
                        phase="Übertragung";percent=n;state((receiver?"T114":"XIAO")+" · Übertragung "+n+" %");
                    }
                    public void onFirmwareValidating(String a){phase("Bootloader prüft Daten");}
                    public void onError(String a,int code,int type,String msg){
                        if(instance!=epoch)return;
                        if(DfuChecklist.retry(receiver,code,type,percent,repeated)){
                            // Nordic has closed GATT. Retry discovery once, never a partial transfer.
                            DfuServiceListenerHelper.unregisterProgressListener(app,listener);
                            listener=null;
                            stage=2;
                            final int next=++epoch;
                            state("4102 · Dienste werden einmal neu gesucht …");
                            ui.postDelayed(()->{
                                if(epoch==next&&stage==2)scanReceiver(address,true);
                            },1500);
                            return;
                        }
                        lastFailure=DfuStatus.describe(receiver,target,phase,percent,code,type,msg);
                        complete("DFU-Fehler "+code+" · Gerät mit Strom versorgt lassen");
                    }
                    public void onDfuAborted(String a){if(instance==epoch)complete("Abgebrochen · Wiederholung oder USB erforderlich");}
                    public void onDfuCompleted(String a){
                        if(instance!=epoch)return;
                        percent=-1;stage=4;state("Neustart · Version wird geprüft …");
                        timeout(85000,4,"Übertragen · Version noch nicht bestätigt, Verbindung prüfen");
                    }
                };
                DfuServiceListenerHelper.registerProgressListener(app,listener,address);
                DfuServiceInitiator.createDfuNotificationChannel(app);
                new DfuServiceInitiator(address).setDeviceName(receiver?"W447 T114":"W447 XIAO")
                    .setZip(payload.getAbsolutePath()).setKeepBond(true).setForceDfu(true)
                    .disableMtuRequest().setPacketsReceiptNotificationsEnabled(true)
                    .setPacketsReceiptNotificationsValue(10).setNumberOfRetries(0)
                    .setForeground(true).start(app,Updater.class);
            }catch(Exception e){complete("Bootloader nicht erreichbar · Kopplung prüfen");}
        },delay);
    }
}
