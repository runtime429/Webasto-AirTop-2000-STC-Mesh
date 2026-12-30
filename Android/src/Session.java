package de.vito.fernwaerme;
import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.bluetooth.*;
import java.io.IOException;
import java.util.Locale;
import android.os.*;
import java.util.concurrent.atomic.AtomicReference;
import static de.vito.fernwaerme.Wire.*;

public final class Session extends Service {
    static volatile Session current;
    static volatile Home screen;
    static volatile String notice="Bereit für USB oder Bluetooth";
    volatile Local.State local;
    volatile String remote="–",signal="–";
    volatile int rssi,loRaPercent=-1;
    volatile long sampleMillis=-1;
    // Keep only the running command's settings across activity recreation.
    int profileTarget,profileMinutes;
    long profileEnd;
    volatile boolean wireless;
    volatile boolean usbSwitch;
    private BluetoothDevice phonePeer;
    private final AtomicReference<byte[]> admin=new AtomicReference<>();
    private final Local.Recovery recovery=new Local.Recovery();
    private volatile long generation;
    long connectionId(){return generation;}
    private int taskId;
    private final Runnable deadline=()->{
        if(this.live&&!usbSwitch&&recovery.expired(now()))expired();
    };
    void manage(byte[] b){if(live&&ready&&!wireless&&screen!=null)admin.set(b);}
    final WBusCapture capture=new WBusCapture();
    static java.io.File logDirectory(Context c){return new java.io.File(c.getFilesDir(),"wbus");}
    volatile int recorderState=-1; // unknown, off, direct, independent LoRa, flash fault
    boolean radioRecording(){return recorderState==1||recorderState==2;}
    void requestCapture(boolean on){
        if(!live||!ready||UpdateBundle.revision(remote)<11)return;
        if(!direct()){
            if(UpdateBundle.revision(remote)>=13&&recorderState>=0&&recorderState<3&&on!=radioRecording())
                request(on?RECORD_ON:RECORD_OFF,24,40);
            return;
        }
        capture.request(on);refreshView();
    }
    private void traceStatus(){
        refreshView();
        ui.post(()->{if(live&&current==this&&nm!=null)nm.notify(1,notification(notice,false,null));});
    }
    private void refreshView(){
        ui.post(()->{if(live&&current==this&&screen!=null)screen.diagnostics();});
    }
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Alerts alerts=new Alerts();
    final RadioContact radioContact=new RadioContact();
    private final Local.Commands manual=new Local.Commands();
    final DiagnosticQueue diagnoses=new DiagnosticQueue();
    synchronized void diagnose(int mask){
        if(!direct()||!live||!ready||leaveDirect||screen==null||UpdateFlow.running()||
           UpdateFlow.verifying()||(busy&&!diagnoses.busy()))return;
        diagnoses.offer(mask,now());busy=true;screen.render(null);
    }
    private final ReceiverAccess.Renewal renewal=new ReceiverAccess.Renewal();
    volatile String bluetoothStatus="";
    volatile boolean grantConfirmed;
    private volatile boolean leaveDirect;
    volatile boolean live,ready,busy,active;
    private volatile long next;
    private volatile boolean openingSample=true,retryQueued;
    volatile boolean sampling;
    synchronized boolean maintenance(boolean receiver){
        if(direct()||!live||!ready||busy||sampling||active||screen==null||(!receiver&&!wireless))return false;
        Job task=new Job(receiver?UPDATE:INFO,24,40,now());
        busy=true;updateRequest=task;
        if(!manual.offer(task)){busy=false;updateRequest=null;return false;}
        return true;
    }
    private volatile Job updateRequest;
    private void updateLost(){
        if(updateRequest!=null){updateRequest=null;busy=false;UpdateFlow.fail("Keine Freigabe vom T114");}
    }
    void opened(){
        if(UpdateFlow.running())return;
        if(live&&!busy&&!sampling&&!retryQueued){openingSample=true;next=0;}
    }
    private UsbManager usb;
    private volatile String device;
    private volatile boolean usbDrop;
    final History history=new History();
    private NotificationManager nm;
    private PowerManager.WakeLock lock;
    private static long now(){return SystemClock.elapsedRealtime();}
    private final BroadcastReceiver unplug=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){
            UsbDevice d=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            if(live&&!direct()&&!wireless&&d!=null&&d.getDeviceName().equals(device)){
                usbDrop=true;ready=false;
            }
        }
    };
    public IBinder onBind(Intent i){return null;}
    private final Runnable ageReading=()->{
        if(!live||current!=this||history.last()==null)return;
        if(!history.old(now())){scheduleAge();return;}
        nm.notify(1,notification(notice,false,null));
        if(screen!=null)screen.render(null);
    };
    private void scheduleAge(){
        ui.removeCallbacks(ageReading);
        ui.postDelayed(ageReading,history.untilOld(now()));
    }
    private Notification notification(String s,boolean event,Result result){
        long elapsed=now();
        boolean heating=!event&&ready&&active&&profileMinutes>0;
        History.Point last=event?null:history.last();
        boolean old=history.old(elapsed);
        String title=heating||last!=null?history.title(elapsed,heating?profileTarget:0):"Vito · Standheizung";
        String line=s;
        if(heating&&(s.contains("\n")||result!=null&&result.active())){
            long mins=Math.max(0,(profileEnd-elapsed+59999L)/60000);
            line=Alerts.label(result==null?6:result.code)+" · "+mins+" min übrig";
        }
        if(old&&last!=null)line+=" · Stand "+history.timestamp();
        if(!event&&(direct()?capture.recording:radioRecording()))line=(direct()&&archive==null?"W-Bus REC · ":"W-Bus + LoRa REC · ")+line;
        String expanded=line;
        if(heating && result!=null && result.readError!=0)expanded+="\n"+s;
        if(heating && !old && Monitoring.measured(result)){
            expanded+=String.format(Locale.GERMANY,"\n%.2f V · Flamme %s",result.mv/1000f,
                result.flame<0?"unbekannt":result.flame==1?"an":"aus")+(result.watts>=0?" · "+result.watts+" W":"");
        }
        if(!event&&!direct()&&ready&&loRaPercent>=0&&radioContact.recent(elapsed))expanded+="\n"+Monitoring.reception(loRaPercent);
        if(!event&&history.last()!=null)expanded+="\nLetzte Messung · "+history.timestamp();
        PendingIntent tap=PendingIntent.getActivity(this,0,new Intent(this,Home.class),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(this,event?"events":"usb")
            .setSmallIcon(R.drawable.heat).setContentTitle(title)
            .setContentText(line).setStyle(new Notification.BigTextStyle().bigText(expanded)).setContentIntent(tap)
            .setOnlyAlertOnce(!event)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(event).setOngoing(!event);
        if(last!=null)b.setSmallIcon(TemperatureIcon.make(last.temp,old));
        if(event)b.setTimeoutAfter(60000).setAutoCancel(true);
        return b.build();
    }
    private void update(String s,String alarm,Result result){
        update(s,alarm,result,false);
    }
    private void update(String s,String alarm,Result result,boolean gap){
        if(!live)return;
        long epoch=generation,elapsed=now(),wall=System.currentTimeMillis();
        ui.post(()->{
            if(!live||current!=this||generation!=epoch)return;
            history.accept(result,gap,elapsed,wall);
            if(Monitoring.measured(result))scheduleAge();
            notice=s;
            if(!active)profileMinutes=0;
            else if(result!=null&&result.active()){
                profileTarget=result.target;profileMinutes=result.duration;
                profileEnd=elapsed+result.left*1000L;
            }
            nm.notify(1,notification(s,false,result));
            if(!alarm.isEmpty())nm.notify(2,notification(alarm,true,null));
            if(screen!=null)screen.render(result);
        });
    }
    public int onStartCommand(Intent i,int flags,int id){
        if(UsbSetup.open||UpdateFlow.usbRunning()){stopSelf();return START_NOT_STICKY;}
        if(live){
            if(!direct()&&wireless&&i!=null&&i.hasExtra("port")){
                UsbDevice cable=usb.getDeviceList().get(i.getStringExtra("port"));
                if(cable!=null&&Cdc.candidate(cable)&&usb.hasPermission(cable)){
                    device=cable.getDeviceName();usbSwitch=true;ready=false;
                    resetJobs();history.gap();update("Wechsle zu USB …","",null);
                }
            }
            return START_NOT_STICKY;
        }
        usb=getSystemService(UsbManager.class);nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("usb","Verbindung zum Sender",NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel("events","Heizungsmeldungen",NotificationManager.IMPORTANCE_HIGH));
        notice="XIAO wird geprüft …";
        try{startForeground(1,notification(notice,false,null));}
        catch(SecurityException denied){end("Verbindungsberechtigung fehlt");return START_NOT_STICKY;}
        taskId=i==null?-1:i.getIntExtra("task",-1);
        device=i==null||!i.hasExtra("port")?"":i.getStringExtra("port");
        wireless=i!=null&&i.hasExtra("ble");
        DirectLease lease=i!=null&&i.getBooleanExtra("resumeDirect",false)?DirectLease.restore(this):null;
        if(lease!=null){
            directUntil=lease.end;directTicket=lease.ticket;
        }else if(i!=null&&i.getBooleanExtra("resumeDirect",false)){
            end("Bluetooth-Freigabe abgelaufen · über XIAO aktivieren");return START_NOT_STICKY;
        }else if(wireless){
            try{
                BluetoothAdapter a=getSystemService(BluetoothManager.class).getAdapter();
                for(BluetoothDevice pair:a.getBondedDevices())
                    if(pair.getAddress().equals(i.getStringExtra("ble")))phonePeer=pair;
            }catch(RuntimeException denied){phonePeer=null;}
            if(phonePeer==null){end("XIAO zuerst über USB koppeln");return START_NOT_STICKY;}
        }else{
            UsbDevice d=usb.getDeviceList().get(device);
            if(d==null||!Cdc.candidate(d)||!usb.hasPermission(d)){end("USB-Freigabe fehlt");return START_NOT_STICKY;}
        }
        live=true;current=this;
        IntentFilter filter=new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(unplug,filter,RECEIVER_EXPORTED);else registerReceiver(unplug,filter);
        lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Vito:USB");
        lock.setReferenceCounted(false);lock.acquire(10800000L);
        if(screen!=null)screen.render(null);
        new Thread(this::loop,"XIAO-Link").start();
        return START_NOT_STICKY;
    }
    private synchronized void resetJobs(){
        diagnoses.reset();recorderState=-1;
        grantConfirmed=false;bluetoothStatus="";renewal.reset();generation++;busy=active=sampling=retryQueued=false;sampleMillis=-1;manual.reset();admin.set(null);
        local=null;rssi=0;radioContact.reset();loRaPercent=-1;remote=signal="–";next=0;
    }
    void end(String message){
        updateLost();
        ui.removeCallbacks(deadline);ui.removeCallbacks(ageReading);
        live=false;ready=false;resetJobs();history.clear();notice=message;
        if(current==this)current=null;
        if(screen!=null)screen.render(null);
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    private void expired(){
        if(!live||current!=this||usbSwitch||direct()||!recovery.expired(now()))return;
        boolean ble=wireless;
        end(transport()+" getrennt · Heizstatus unbekannt");
        if(!ble||UsbFlasher.attached(usb))return;
        if(screen!=null)screen.finishAndRemoveTask();
        else for(ActivityManager.AppTask t:getSystemService(ActivityManager.class).getAppTasks()){
            ActivityManager.RecentTaskInfo a=t.getTaskInfo();
            if((Build.VERSION.SDK_INT>=29?a.taskId:a.id)==taskId)t.finishAndRemoveTask();
        }
    }
    @Override public void onTaskRemoved(Intent i){if(live)end("Überwachung beendet");}
    public void onDestroy(){
        ui.removeCallbacks(deadline);ui.removeCallbacks(ageReading);
        updateLost();live=false;history.clear();
        if(current==this)current=null;
        if(lock!=null&&lock.isHeld())lock.release();
        try{unregisterReceiver(unplug);}catch(IllegalArgumentException ignored){}
        if(nm!=null)nm.cancel(2);
        super.onDestroy();
    }
    synchronized void request(int cmd,int temp,int duration){
        if(cmd==HOURS||cmd==ERRORS){diagnose(cmd==HOURS?DiagnosticQueue.TIME:DiagnosticQueue.FAULTS);return;}
        if(cmd==BT_ON&&direct())return;
        if((cmd==RECORD_ON||cmd==RECORD_OFF)&&(direct()||UpdateBundle.revision(remote)<13))return;
        if((cmd>=BT_ON)&&(busy||sampling||screen==null||UpdateFlow.verifying()))return;
        if(UpdateFlow.running()||!live||!ready||((cmd==START||cmd==ADJUST)&&(busy||screen==null)))return;
        if(cmd==STOP){renewal.reset();diagnoses.reset();}
        if(!manual.offer(new Job(cmd,temp,duration,now())))return;
        if(cmd==START||cmd==ADJUST||cmd==STOP||cmd>=BT_ON)busy=true;
        if(screen!=null)screen.render(null);
    }
    synchronized boolean renewPairing(){
        if(!live||direct()||!ready||busy||sampling||screen==null||UpdateFlow.running()||
                UpdateFlow.verifying()||UpdateBundle.revision(remote)<10)return false;
        Job close=new Job(BT_OFF,24,40,now());
        renewal.arm(close);
        if(!manual.offer(close)){renewal.reset();return false;}
        busy=true;grantConfirmed=false;bluetoothStatus="Alte Freigabe wird geschlossen …";
        refreshView();return true;
    }
    synchronized boolean useDirect(DirectLease access){
        if(!live||busy||direct()||usbSwitch||UpdateFlow.running()||UpdateFlow.verifying()||
           ReceiverAccess.remaining(access.end,now())==0)return false;
        ready=false;leaveDirect=false;directUntil=access.end;directTicket=access.ticket;
        DirectLease.preferDirect(this,true);
        ui.removeCallbacks(deadline);refreshView();return true;
    }
    synchronized boolean useRadio(){
        if(!live||!direct()||busy||UpdateFlow.running()||UpdateFlow.verifying())return false;
        DirectLease.preferDirect(this,false);
        leaveDirect=true;ready=false;pinHint="";refreshView();return true;
    }
    boolean leaving(){return leaveDirect;}
    boolean recoveringUsb(){return live&&!direct()&&!wireless&&!ready&&recovery.until!=0;}
    private String transport(){return direct()?"T114 direkt":wireless?"Bluetooth":"USB";}
    private UsbDevice findUsb(){
        java.util.Map<String,UsbDevice> devices=usb.getDeviceList();
        UsbDevice same=devices.get(device);
        if(same!=null&&Cdc.candidate(same)&&usb.hasPermission(same))return same;
        UsbDevice found=null;
        for(UsbDevice d:devices.values()){
            if(!Cdc.candidate(d))continue;
            if(found!=null)return null;
            found=d;
        }
        if(found==null||!usb.hasPermission(found))return null;
        return found;
    }
    private volatile Result directTicket;
    private volatile long directUntil;
    volatile String pinHint="";
    boolean direct(){return directTicket!=null;}
    long minutesLeft(){return Math.max(0,(directUntil-now()+59999)/60000);}
    private void operateDirect(){
        Result token=directTicket;
        if(token==null)return;
        ready=false;resetJobs();history.gap();
        usbDrop=usbSwitch=false;recovery.good();ui.removeCallbacks(deadline);
        String endMessage="Bluetooth-Fenster beendet";
        long lostAt=now();
        boolean first=true;
        while(live&&!leaveDirect&&direct()&&now()<directUntil){
            try{
                update("Verbinde direkt mit T114 …","",null);
                BluetoothDevice t=UpdateFlow.findReceiver(this,token.address);
                if(!live||leaveDirect||now()>=directUntil)break;
                if(t.getBondState()!=BluetoothDevice.BOND_BONDED){
                    if(!first||screen==null||token.pin==null){
                        endMessage="Kopplung fehlt · T114 erneut koppeln";break;
                    }
                    pinHint=token.pin;
                    update("T114 koppeln · PIN im Verbindungsmenü","",null);
                    for(int i=0;i<22&&live&&!leaveDirect;i++)SystemClock.sleep(250);
                    if(!live||leaveDirect||screen==null||now()>=directUntil){endMessage="Kopplung unterbrochen";break;}
                    if(t.getBondState()==BluetoothDevice.BOND_NONE&&!t.createBond())throw new IOException();
                    long until=now()+85000;
                    while(live&&!leaveDirect&&t.getBondState()!=BluetoothDevice.BOND_BONDED&&now()<until&&now()<directUntil)
                        SystemClock.sleep(250);
                    if(t.getBondState()!=BluetoothDevice.BOND_BONDED){
                        endMessage="Kopplung nicht bestätigt · T114 erneut koppeln";break;
                    }
                    pinHint="";
                }
                first=false;
                if(!live||leaveDirect||now()>=directUntil)break;
                try(BleLink link=new BleLink(this,t,Math.min(now()+25000,directUntil),token.proof)){
                    if(!live||leaveDirect||now()>=directUntil)break;
                    if(directCommands(link)){
                        DirectLease.remove(this);endMessage="T114 Bluetooth ausgeschaltet";break;
                    }
                }
            }catch(Exception e){
                pinHint="";first=false;
                if(ready)lostAt=now();
                boolean uncertain=busy&&!diagnoses.busy();
                ready=false;resetJobs();
                if(uncertain)update("Auftrag unbestätigt · Heizstatus prüfen","Auftrag unbestätigt",null,true);
                if(leaveDirect||now()>=directUntil)break;
                if(now()-lostAt>=35000L){endMessage="Direktverbindung verloren · Freigabe und Kopplung prüfen";break;}
                SystemClock.sleep(1500);
            }
        }
        if(leaveDirect)endMessage="Direktverbindung getrennt";
        if(now()>=directUntil)DirectLease.remove(this);
        if(live)DirectLease.preferDirect(this,false);
        pinHint="";ready=false;resetJobs();bluetoothStatus=endMessage;leaveDirect=false;directTicket=null;
        java.util.Arrays.fill(token.proof,(byte)0);token.pin=null;
        if(!live)return;
        recovery.good();openingSample=false;
        try{
            UsbDevice x=findUsb();
            if(x!=null){wireless=false;device=x.getDeviceName();}
            else{
                String saved=getSharedPreferences("peer",0).getString("address","");
                if(phonePeer==null&&!saved.isEmpty())
                    for(BluetoothDevice d:getSystemService(BluetoothManager.class).getAdapter().getBondedDevices())
                        if(saved.equals(d.getAddress()))phonePeer=d;
                if(phonePeer==null)throw new IOException();
                wireless=true;
            }
        }catch(Exception ex){
            final String text=endMessage+" · XIAO nicht verfügbar";
            live=false;ui.post(()->{if(current==this)end(text);});return;
        }
        update(endMessage+" · wechsle zum XIAO","",null);
    }

    private WBusArchive archive;
    private boolean directCommands(BleLink link)throws IOException{
        try{return directLoop(link);}
        finally{
            if(archive!=null){
                byte[] remaining;
                while((remaining=link.busPackets.poll())!=null)archive.accept(remaining,now());
                archive.close();archive=null;traceStatus();
            }else if(capture.busy()){
                byte[] remaining;
                while((remaining=link.busPackets.poll())!=null)capture.accept(remaining,now(),System.currentTimeMillis());
                capture.close("Direktverbindung beendet");
                traceStatus();
            }
        }
    }
    private boolean directLoop(BleLink link)throws IOException{
        Monitoring monitor=new Monitoring();
        Job job=new Job(INFO,24,40,now());link.send(job.frame());
        long sent=now(),pulse=sent,lastView=0;
        String lastMessage="";
        java.io.File logs=logDirectory(this);
        boolean repeated=false;
        while(live&&!leaveDirect&&now()<directUntil){
            long n=now();
            if(!lock.isHeld())lock.acquire(10800000L);
            if(n-pulse>=30000){pulse=n;refreshView();}
            if(ready&&UpdateBundle.revision(remote)>=11){
                boolean was=capture.recording;
                byte[] packet;
                byte[] request=null;
                if(archive!=null){
                    while((packet=link.busPackets.poll())!=null)archive.accept(packet,n);
                    request=archive.tick(n,System.currentTimeMillis());
                }else{
                    while((packet=link.busPackets.poll())!=null)capture.accept(packet,n,System.currentTimeMillis());
                    if(capture.busy())request=capture.tick(logs,n,System.currentTimeMillis());
                }
                if(request!=null)link.send(request);
                if(was!=capture.recording||(!lastMessage.equals(capture.message)&&n-lastView>=750)){
                    lastView=n;lastMessage=capture.message;traceStatus();
                }
            }
            Job task=ready?manual.take():null;
            if(task==null&&ready&&job==null&&diagnoses.busy()){
                if(diagnoses.expired(n)){
                    diagnoses.reset();busy=false;
                    update("Diagnose abgelaufen · bitte neu anfordern","",null);continue;
                }
                task=diagnoses.take(n,UpdateBundle.revision(remote),active);
            }
            if(task!=null){
                if(n>=task.deadline){busy=false;update("Auftrag abgelaufen","",null);continue;}
                if(job!=null&&!job.read()&&task.command!=STOP){busy=false;continue;}
                if(task.recorder()||task.command==BT_ON||task.command==UPDATE)throw new IOException();
                job=task;repeated=retryQueued=false;
                sampling=job.command==SAMPLE;
                sent=n;link.send(job.frame());
                update(job.diagnostic()?"Diagnose wird gelesen …":"T114 · Auftrag gesendet","",null);
            }else if(job==null&&!diagnoses.busy()&&n>=next){
                repeated=retryQueued;retryQueued=false;
                int op=repeated?SAMPLE:Monitoring.poll(false,active,openingSample);
                openingSample=false;
                job=new Job(op,24,40,n);sampling=op==SAMPLE;sent=n;link.send(job.frame());
            }
            if(job!=null&&n>=job.deadline&&job.diagnostic()){
                diagnoses.reset();busy=false;job=null;next=n+22000;
                update("Diagnose · keine Antwort vom T114","",null);continue;
            }
            if(job!=null&&n>=job.deadline)throw new IOException();
            if(job!=null&&job.confirm(n)){
                if(!live||leaveDirect||now()>=directUntil)return false;
                link.send(job.frame());
            }
            byte[] data=link.directRead();
            if(data==null||job==null||!live||leaveDirect)continue;
            long time=now();Result r=job.receive(data,time);
            if(r==null)continue;
            int cmd=job.command;
            if(cmd==BT_OFF){if(r.code==1)return true;throw new IOException();}
            if(job.diagnostic()){
                if(r.waitStage!=0){diagnoses.progress(r,time);refreshView();continue;}
                String text=diagnoses.finish(cmd,r,time);
                job=null;sampling=false;next=time+22000;
                if(text==null){refreshView();continue;}
                busy=diagnoses.busy();
                long stamp=generation;
                ui.post(()->{if(screen!=null&&live&&direct()&&generation==stamp)screen.showDiagnostic(text);});
                update(r.readError==0?"T114 direkt · Diagnose abgeschlossen":"Diagnose · "+Monitoring.readFailure(r.readError),"",null);
                continue;
            }
            if(cmd==INFO){
                if(UpdateBundle.revision(r.firmware)<10)throw new IOException();
                remote=r.firmware;
                Result ticket=directTicket;
                if(ticket==null||!live||leaveDirect)return false;
                ticket.pin=null;
                if(!DirectLease.store(this,ticket,directUntil)){
                    ui.post(()->{if(screen!=null)android.widget.Toast.makeText(screen,"T114-Zugang nur für diese Sitzung verfügbar",android.widget.Toast.LENGTH_LONG).show();});
                }
                if(UpdateBundle.revision(remote)>=12)archive=new WBusArchive(logs,ticket.address,capture,UpdateBundle.revision(remote)>=13);
                bluetoothStatus="";ready=true;openingSample=true;
            }
            if(cmd==SAMPLE){
                if(Monitoring.measured(r))sampleMillis=time-sent;
                if(Monitoring.measured(r)||r.readError>=0x83)diagnoses.measured(time);
            }
            boolean was=active;active=r.active()||(r.code==3&&was);
            job=null;sampling=false;busy=diagnoses.busy();
            retryQueued=Monitoring.retry(cmd,r,was,repeated);
            next=retryQueued?time+Monitoring.RETRY_MS:openingSample?0:time+Monitoring.delay(cmd,r,was);
            String alarm=alerts.update(r);
            if(monitor.warn(cmd,r))alarm="Keine gültigen Sensordaten · Abfrage läuft weiter";
            String text=cmd==SAMPLE&&r.mv==0?Monitoring.readNotice(r,retryQueued):Monitoring.label(r);
            update("T114 direkt · "+text,alarm,r,cmd==SAMPLE&&r.mv==0);
        }
        return false;
    }

    private String usbProblem;
    private void loop(){
        SenderHandshake.Opening opening=new SenderHandshake.Opening();
        while(live){
            if(direct()){operateDirect();continue;}
            if(UpdateFlow.senderTransfer()){SystemClock.sleep(350);continue;}
            if(usbSwitch){wireless=false;usbSwitch=false;resetJobs();openingSample=true;}
            if(recovery.expired(now())){ui.post(this::expired);return;}
            long cutoff=recovery.until==0?now()+24000:recovery.until;
            boolean initialUsb=!wireless&&!recovery.restored;
            usbProblem="USB-Port nicht verfügbar";
            try{
                if(initialUsb&&!opening.begin(now()))throw new IOException();
                usbDrop=false;
                UsbDevice d=wireless?null:findUsb();
                if(!wireless){
                    if(d==null)throw new IOException("USB");
                    device=d.getDeviceName();
                }
                try(Link link=wireless?new BleLink(this,phonePeer,cutoff):new Cdc(usb,d)){
                    if(live&&!usbSwitch&&!usbDrop)communicate(link,d,initialUsb?opening:null);
                }
            }catch(IOException|RuntimeException e){ /* No command or packet log. */ }
            updateLost();
            if(!live)return;
            if(direct())continue;
            if(UpdateFlow.senderTransfer()){ready=false;resetJobs();continue;}
            if(usbSwitch)continue;
            boolean uncertain=busy;
            boolean firstLoss=recovery.until==0;
            ready=false;
            if(firstLoss)resetJobs();
            recovery.lost(now());
            if(!recovery.restored){
                if(initialUsb&&!usbDrop&&opening.retry(now())&&!UpdateFlow.usbRunning()){
                    update("USB · "+usbProblem+" · verbinde erneut …","",null);
                    SystemClock.sleep(650);
                    if(!usbDrop)continue;
                }
                String why=wireless?"Bluetooth nicht verfügbar · USB-Kopplung prüfen":
                    usbDrop?"USB · XIAO getrennt":"USB · "+usbProblem+" · Kabel und Freigabe prüfen";
                ui.post(()->{if(live)end(why);});return;
            }
            if(!recovery.retry(now())){ui.post(this::expired);return;}
            if(firstLoss){
                ui.postDelayed(deadline,Math.max(1,recovery.until-now()));
                String msg=transport()+" unterbrochen · verbinde erneut (bis 60 s)";
                update(msg,uncertain?"Auftrag unbestätigt · Heizstatus prüfen":msg,null,true);
            }
            SystemClock.sleep(recovery.backoff(now()));
        }
    }
    private void communicate(Link cable,UsbDevice d,SenderHandshake.Opening opening)throws IOException{
            Route route=null;
            Monitoring monitor=new Monitoring();
            long started=now(),heartbeat=started,checked=started;
            SenderHandshake handshake=new SenderHandshake(!wireless,started);
            Job job=null;Decoder decoder=new Decoder();byte[] buffer=new byte[516];
            long inspect=0,lastLocal=started,sentAt=0;boolean legacyInfo=false,repeated=false;
            while(live&&!usbSwitch&&!usbDrop&&!direct()){
                long n=now();
                if(recovery.expired(n))break;
                if(ready&&n-lastLocal>(wireless?36000L:10000L))break;
                if(n-checked>1000){
                    checked=n;
                    if(!wireless&&(!usb.getDeviceList().containsKey(device)||!usb.hasPermission(d)))break;
                    if(!lock.isHeld())lock.acquire(10800000L);
                }
                if(!ready){
                    usbProblem=handshake.waiting();
                    if((opening!=null&&opening.expired(n))||handshake.stalled(n)||
                       n-started>(recovery.until==0?30000L:12000L))break;
                    byte[] setup=handshake.request(n);
                    if(setup!=null)cable.send(setup);
                }
                if(ready&&n-heartbeat>12000){cable.send(new PB().b(7,new PB().u(1,1).toByteArray()).toByteArray());heartbeat=n;}
                if(ready){
                    if(UpdateFlow.verifying()){
                        if(UpdateFlow.isSender()&&local!=null)UpdateFlow.confirm(local.version);
                        else if(job==null)next=0;
                    }
                    byte[] localCommand=admin.getAndSet(null);
                    if(!wireless&&localCommand!=null){
                        cable.send(localCommand);java.util.Arrays.fill(localCommand,(byte)0);
                    }
                    if(n>=inspect){
                        inspect=n+(wireless?12000:1800);
                        cable.send(Local.message(wireless?Local.GET:Local.KEEP));
                    }
                    Job task=manual.take();
                    if(task==null&&job==null)task=renewal.next(n);
                    if(task!=null&&now()>=task.deadline){
                        renewal.reset();busy=false;update("Auftrag abgelaufen · bitte neu bestätigen","",null);continue;
                    }
                    if(task!=null && (job==null||job.read()||task.command==STOP)){
                        repeated=retryQueued=false;
                        job=task;sampling=task.command==SAMPLE;openingSample=false;
                        sentAt=now();
                        if(task.command==BT_ON||task.command==BT_OFF){
                            grantConfirmed=false;
                            bluetoothStatus=task.command==BT_ON?"Freigabe angefordert …":"Ausschalten angefordert …";
                        }
                        update(task.recorder()?"LoRa · warte auf Aufnahmebestätigung …":task.command==BT_ON?"T114 Bluetooth wird freigegeben …":task.command==BT_OFF?"T114 Bluetooth wird beendet …":task==updateRequest?"Freigabe für Firmwareupdate …":task.read()?"Aktualisiere …":task.command==STOP?"Stopp angefordert …":"Warte auf Heizbestätigung …","",null);
                        cable.send(route.toRadio(job.radioFrame(System.currentTimeMillis())));
                    }else if(job==null && n>=next && !UpdateFlow.running()){
                        repeated=retryQueued;retryQueued=false;
                        int op=UpdateFlow.verifying()?INFO:repeated?SAMPLE:Monitoring.poll(legacyInfo,active,openingSample);
                        job=new Job(op,24,40,n,remote.equals("–"));
                        if(op==INFO)legacyInfo=false;
                        sampling=job.command==SAMPLE;
                        if(sampling){
                            openingSample=false;
                            if(!active)update("Fühlertemperatur wird abgefragt …","",null);
                        }
                        sentAt=now();
                        cable.send(route.toRadio(job.radioFrame(System.currentTimeMillis())));
                    }
                    if(job!=null&&n>=job.deadline){
                        monitor.radioTimeout(job.command);
                        radioContact.timeout();loRaPercent=-1;signal="–";refreshView();
                        if(job.read()||job.recorder())recorderState=-1;
                        if(job.recorder()){
                            job=null;busy=false;next=0;
                            update("Aufnahme unbestätigt · Status wird geprüft","",null);continue;
                        }
                        if(job==updateRequest){updateLost();job=null;next=0;continue;}
                        if(job.command==BT_ON||job.command==BT_OFF){
                            renewal.reset();job=null;busy=false;next=0;
                            bluetoothStatus="Keine Bestätigung · Bluetooth-Status unbekannt";
                            update(bluetoothStatus,"",null);continue;
                        }
                        if(job.command==INFO){job=null;next=0;update("LoRa · T114 antwortet noch nicht","",null,true);continue;}
                        retryQueued=Monitoring.retry(job.command,null,active,repeated);
                        boolean read=job.read();job=null;busy=sampling=false;
                        active=false;loRaPercent=-1;signal="–";next=n+(retryQueued?Monitoring.RETRY_MS:30000);
                        String msg=read?"LoRa · keine Antwort vom T114"+(retryQueued?" · Neuer Versuch in 21 s":""):"LoRa · Befehl unbestätigt · vor Ort prüfen";
                        update(msg,read?alerts.timeout():msg,null,true);
                    }
                    if(job!=null&&job.confirm(n)){
                        if(!live||!ready||usbSwitch||usbDrop||now()>=job.deadline||(!wireless&&(!usb.getDeviceList().containsKey(device)||!usb.hasPermission(d))))break;
                        cable.send(route.toRadio(job.radioFrame(System.currentTimeMillis())));
                    }
                }
                int len=cable.read(buffer);
                for(int pos=0;pos<len&&live&&!usbSwitch&&!usbDrop&&!direct();pos++){
                    byte[] message=decoder.push(buffer[pos]);
                    if(message==null)continue;
                    if(Local.response(message)){
                        lastLocal=now();local=new Local.State(message);rssi=cable.signal();
                        if(!ready&&handshake.profile(local.op,lastLocal)){
                            if(recovery.expired(lastLocal)||(opening!=null&&opening.expired(lastLocal))||
                               !live||usbDrop||usbSwitch)return;
                            int sender=handshake.sender();
                            try{route=new Route(message,sender);}
                            catch(IllegalArgumentException ex){
                                live=false;
                                ui.post(()->{if(current==this)end(message.length==64?"R9 zuerst per USB installieren":"Gerätepaar per USB einrichten · Profil prüfen");});
                                return;
                            }
                            recovery.good();ui.removeCallbacks(deadline);
                            ready=true;update(transport()+" verbunden · prüfe T114 …","",null);
                        }
                        refreshView();continue;
                    }
                    Fields f; byte[] payload=null;
                    try{
                        f=new Fields(message);
                        if(!ready){handshake.config(f,now());continue;}
                        if(f.bytes[2]!=null&&ready&&job!=null)payload=route.fromRadio(f);
                    }catch(RuntimeException malformed){continue;}
                    if(job==null||payload==null)continue;
                    long arrived=now();
                    int before=job.phase;
                    Result r=job.receive(payload,arrived);
                    // A matching challenge also proves that the receiver answered.
                    if(r==null&&!(before==1&&job.phase==2))continue;
                    Fields packet=new Fields(f.bytes[2]);
                    loRaPercent=Monitoring.strength(packet.n[12]);
                    signal=loRaPercent<0?"–":String.format(Locale.GERMANY,"%d dBm · SNR %.1f dB",packet.n[12],Float.intBitsToFloat(packet.n[8]));
                    radioContact.answered(arrived);refreshView();
                    if(r==null)continue;
                    UpdateFlow.radioAnswered(this);
                    if(r.recorderState>=0)recorderState=r.recorderState;
                    if(job.recorder()){
                        // A recorder ACK never changes heater status, profile or alarm state.
                        recorderState=r.code==1?2:r.code==2?0:r.code==4?3:-1;
                        String text=r.code==1?"T114 zeichnet auf · bis zum manuellen Ausschalten":r.code==2?"Aufnahme beendet":
                                    r.code==4?"T114 · Flashfehler":"Aufnahme belegt · Status wird geprüft";
                        job=null;busy=false;next=0;update(text,"",null);continue;
                    }
                    if(job==updateRequest){
                        boolean target=job.command==UPDATE;
                        updateRequest=null;job=null;next=0;busy=sampling=false;
                        if(!UpdateFlow.running())continue;
                        if(target && r.proof!=null) UpdateFlow.receiver(r);
                        else if(!target && r.code==5 && cable instanceof BleLink){
                            try{UpdateFlow.sender((BleLink)cable);ready=false;return;}
                            catch(Exception error){UpdateFlow.fail("XIAO-Freigabe fehlgeschlagen");}
                        }else UpdateFlow.fail("Keine Freigabe · Heizung, Busruhe, Aufnahme und T114-Direktfenster prüfen");
                        continue;
                    }
                    if(job.command==BT_ON||job.command==BT_OFF){
                        boolean reopen=renewal.answered(job,r.code,arrived);
                        if(job.command==BT_ON&&r.code==1&&r.proof!=null){
                            // The grant belongs to the receiver, not to the app's selected transport.
                            DirectLease.preferDirect(this,false);
                            boolean saved=DirectLease.store(this,r,sentAt+DirectLease.WINDOW);
                            grantConfirmed=true;
                            bluetoothStatus=saved?"Bestätigt · für die Kopplung „Bluetooth direkt“ wählen":"Freigabe nur für diese App-Sitzung";
                        }else if(job.command==BT_OFF&&r.code==1){
                            DirectLease.remove(this);
                            bluetoothStatus=reopen?"Neue Freigabe wird vorbereitet …":"Aus bestätigt";
                        }else bluetoothStatus="Abgelehnt · bei bestehender Freigabe zuerst deaktivieren";
                        job=null;busy=reopen;next=reopen?arrived+1800:0;
                        update("T114 Bluetooth · "+bluetoothStatus,"",null);continue;
                    }
                    if(job.command==INFO && UpdateFlow.verifying()&&!UpdateFlow.isSender())UpdateFlow.confirm(r.firmware);
                    if(job.command==SAMPLE&&Monitoring.measured(r))sampleMillis=arrived-sentAt;
                    if(r.firmware!=null)remote=r.firmware;
                    else if(job.read()&&remote.equals("–"))legacyInfo=true;
                    int cmd=job.command;job=null;
                    boolean was=active;
                    active=r.active()||(r.code==3&&was);
                    if(!UpdateFlow.verifying()&&monitor.resumeSample(cmd,r))openingSample=true;
                    retryQueued=Monitoring.retry(cmd,r,was,repeated);
                    next=retryQueued?arrived+Monitoring.RETRY_MS:
                         openingSample||legacyInfo?0:arrived+Monitoring.delay(cmd,r,was);
                    busy=sampling=false;
                    if(cmd==INFO&&r.code==5&&!was){
                        refreshView();continue;
                    }
                    String s=Monitoring.label(r);
                    String alarm=alerts.update(r);
                    if(monitor.warn(cmd,r))alarm="Keine gültigen Sensordaten · Abfrage läuft weiter";
                    if(cmd==SAMPLE&&r.mv==0&&(active||r.code==5))s=Monitoring.readNotice(r,retryQueued);
                    if(cmd==STOP&&r.code==5)alarm="Kein eigener Fernstart · Brennerzustand unbekannt";
                    if(cmd==STOP&&r.code==2)active=false;
                    update(s,alarm,r,cmd==SAMPLE&&r.mv==0);
                }
            }
    }
}
