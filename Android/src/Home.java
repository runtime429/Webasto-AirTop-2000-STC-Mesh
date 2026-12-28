package de.vito.fernwaerme;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class Home extends Activity {
    final AppRelease releases=new AppRelease(this);
    private static final String PERMIT="de.vito.fernwaerme.USB";
    private static final int INK=0xfff4f7fb,MUTED=0xffb0bfd0,BLUE=0xff48baff,FIRE=0xffffa36b,
        ORANGE=0xffff913b,PAPER=0xff090c10,WHITE=Color.WHITE,SOFT=0xff202b37,CARD=0xff141b24;
    private LinearLayout body;
    private TextView brand,status,actual,target,remaining,voltage,flame,reception,details;
    private Button connection,start,stop,pair,list,disconnect,hours,faults,radioRoute,bleRoute,btOn,btOff,repair;
    private Switch debugSwitch;
    private TextView grantStatus,routeStatus;
    private TextView debugStatus;
    private Button recordings;
    private String saveLog;
    void showDiagnostic(int cmd,String text){
        if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle(cmd==Wire.HOURS?"Betriebsstunden":"Fehlerspeicher")
            .setMessage(text).setPositiveButton("Schließen",null).show();
    }
    private void hint(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private boolean switchingAllowed(){
        return !UsbSetup.open&&!UpdateFlow.running()&&!UpdateFlow.verifying()&&pending==null;
    }
    private void changeBluetooth(boolean on){
        Session s=Session.current;
        if(s==null||!s.ready||s.busy||s.sampling||!switchingAllowed())return;
        final boolean direct=s.direct();
        new AlertDialog.Builder(this).setTitle(on?"Bluetooth am T114 aktivieren?":"Bluetooth am T114 deaktivieren?")
            .setMessage(on?"Sechs Stunden ab Freigabe. Die App bleibt über den XIAO auf LoRa. Für eine direkte Verbindung anschließend „Bluetooth direkt“ wählen.":
                "Die Freigabe endet für alle Smartphones. Die Heizung läuft unabhängig weiter."+
                (direct?" Die App versucht, über den XIAO zu LoRa zurückzukehren.":""))
            .setNegativeButton("Abbrechen",null).setPositiveButton(on?"Aktivieren":"Deaktivieren",(d,w)->{
                if(s==Session.current&&s.ready&&!s.busy&&!s.sampling&&direct==s.direct()&&switchingAllowed())
                    s.request(on?Wire.BT_ON:Wire.BT_OFF,24,40);
                else hint("Verbindung oder Auftrag hat sich geändert. Bitte erneut versuchen.");
            }).show();
    }
    private void route(boolean direct){
        Session s=Session.current;
        if(!switchingAllowed()||(s!=null&&s.busy)){hint("Bitte laufenden Vorgang abwarten.");return;}
        if(!direct){
            if(s==null){DirectLease.preferDirect(this,false);useUsb(true);}
            else if(s.direct()&&!s.useRadio())hint("Wechsel zu LoRa noch nicht möglich.");
            return;
        }
        if(s!=null&&s.direct())return;
        String[] permissions=Build.VERSION.SDK_INT>=31?
            new String[]{"android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT"}:
            new String[]{"android.permission.ACCESS_FINE_LOCATION"};
        for(String p:permissions)if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(permissions,85);return;
        }
        android.bluetooth.BluetoothManager manager=getSystemService(android.bluetooth.BluetoothManager.class);
        android.bluetooth.BluetoothAdapter a=manager==null?null:manager.getAdapter();
        if(a==null||!a.isEnabled()){hint("Bluetooth am Smartphone einschalten.");return;}
        DirectLease lease=DirectLease.restore(this);
        if(lease==null){hint("T114 zuerst über den XIAO freigeben.");diagnostics();return;}
        if(s!=null){
            bluetooth.cancel("");
            if(!s.useDirect(lease))hint("Direktverbindung noch nicht möglich.");
        }else{
            DirectLease.preferDirect(this,true);
            startForegroundService(new Intent(this,Session.class).putExtra("resumeDirect",true).putExtra("task",getTaskId()));
        }
    }
    private void renew(){
        Session s=Session.current;
        if(s==null||s.direct()||!s.ready){
            new AlertDialog.Builder(this).setTitle("T114 neu koppeln")
                .setMessage("XIAO einschalten und mit der App über LoRa verbinden. Die Bluetooth-Freigabe am T114 bleibt beim Wechsel erhalten. Danach erneut „T114 neu koppeln“ wählen.")
                .setNegativeButton("Schließen",null).setPositiveButton("LoRa wählen",(d,w)->route(false)).show();return;
        }
        AlertDialog guide=new AlertDialog.Builder(this).setTitle("T114 neu koppeln")
            .setMessage("1. In Android nur „W447-T114“ entkoppeln, falls vorhanden. „w447-webasto“ ist der XIAO und bleibt gekoppelt.\n\n2. Zurück in die App wechseln und „Neue PIN“ wählen. Der XIAO beendet die bisherige Freigabe für alle Handys und öffnet ein neues 6-Stunden-Fenster.\n\n3. Nach der Bestätigung „Bluetooth direkt“ wählen und die angezeigte PIN in Android eingeben.")
            .setNegativeButton("Abbrechen",null).setNeutralButton("Android öffnen",null)
            .setPositiveButton("Neue PIN",null).show();
        guide.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(s!=Session.current||s.direct()){guide.dismiss();hint("LoRa über XIAO erneut wählen.");return;}
            if(!switchingAllowed()||!s.ready||s.busy||s.sampling){
                hint("Erst die LoRa-Verbindung und laufende Abfragen abwarten.");return;
            }
            if(UpdateBundle.revision(s.remote)<10){hint("Warte auf T114 ab R10.");return;}
            if(Build.VERSION.SDK_INT>=31&&checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"},86);return;
            }
            DirectLease old=DirectLease.restore(this);
            try{
                android.bluetooth.BluetoothAdapter a=getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();
                if(a==null||!a.isEnabled()){hint("Bluetooth am Smartphone einschalten.");return;}
                if(old!=null&&a.getRemoteDevice(old.ticket.address).getBondState()!=android.bluetooth.BluetoothDevice.BOND_NONE){
                    hint("„W447-T114“ zuerst in Android entkoppeln.");return;
                }
            }catch(RuntimeException e){hint("Bluetooth-Berechtigung prüfen.");return;}
            if(s.renewPairing())guide.dismiss();else hint("Bitte laufende Abfrage abwarten.");
        });
        guide.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
                try{startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));}
                catch(ActivityNotFoundException e){hint("Android-Einstellungen → Bluetooth öffnen.");}
            });
    }
    private void choices(Button a,Button b){
        LinearLayout row=group(LinearLayout.HORIZONTAL,0,0);
        for(Button button:new Button[]{a,b}){single(button,11,16);button.setMinHeight(dp(50));}
        cell(row,a,1);row.addView(new View(this),dp(10),1);cell(row,b,1);add(row,12);
    }
    private void selection(Button b,boolean selected,boolean enabled){
        b.setSelected(selected);b.setEnabled(enabled);b.setAlpha(enabled||selected?1f:0.43f);
        b.setBackground(border(selected?0xff075a91:SOFT,selected?BLUE:0xff596472,8));
    }
    private ImageView refresh;
    private Pairing bluetooth;
    UsbSetup setup;
    private Local.State displayed;
    private Cockpit.Line countdown;
    private Cockpit.Stage vehicle;
    private Bars bars;
    private Chart chart;
    private Switch shortGaps;
    private TextView lastReading;
    private Button grant;
    private int chosenTemp=24,chosenTime=40;
    private UsbManager usb;
    private String pending;
    private boolean usbDeclined;
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        public void onReceive(Context c,Intent i){if(Session.screen==Home.this)open();}
    };
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    GradientDrawable shape(int color,int r){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(r));return g;}
    void add(View v,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(margin);body.addView(v,lp);
        v.setSaveEnabled(false);
    }
    TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);t.setSaveEnabled(false);
        if(size>=18)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    TextView title(String s,int size,int color,int margin){
        TextView t=text(s,size,color);add(t,margin);return t;
    }
    LinearLayout group(int direction,int horizontal,int vertical){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(direction);l.setPadding(dp(horizontal),dp(vertical),dp(horizontal),dp(vertical));
        if(direction==LinearLayout.HORIZONTAL)l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    void cell(LinearLayout parent,View view,float weight){
        parent.addView(view,new LinearLayout.LayoutParams(weight>0?0:-2,-2,weight));
    }
    void single(TextView t,int min,int max){
        t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(min,max,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }
    private LinearLayout home,editor,menu,plots;
    private ScrollView scroll;
    private FrameLayout pages;
    private TextView state,transport,minutesNow,plotTitle;
    private Button apply,emergency;
    private final Button[] presets=new Button[4];
    private final int[] times={20,40,60,90};
    private ImageView warmth,linkSymbol;
    private Cockpit.Dial dial;
    private int draftTemp,draftTime;
    private Session editing;
    private long editId;
    private boolean changing;
    private int pad;
    private String present="Aktuell –";
    private static final int CLEAR=0x00000000,EDGE=0xff465566;
    void center(TextView t){t.setGravity(Gravity.CENTER);}
    TextView serif(String value,int size){
        TextView t=text(value,size,INK);t.setTypeface(Typeface.SERIF);t.setLetterSpacing(-.022f);return t;
    }
    
    void line(int margin){
        View v=new View(this);v.setBackgroundColor(0x2bffffff);add(v,margin);v.getLayoutParams().height=Math.max(1,dp(1));
    }
    ImageView symbol(int id,int color){
        ImageView i=new ImageView(this);i.setImageResource(id);i.setColorFilter(color);
        i.setScaleType(ImageView.ScaleType.FIT_CENTER);return i;
    }
    ImageView icon(int id,String label,View.OnClickListener action){
        ImageView i=symbol(id,INK);i.setPadding(dp(12),dp(12),dp(12),dp(12));
        i.setContentDescription(label);i.setOnClickListener(action);
        i.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),shape(CLEAR,24),null));
        return i;
    }
    GradientDrawable border(int fill,int edge,int r){
        GradientDrawable g=shape(fill,r);if(edge!=0)g.setStroke(dp(1),edge);return g;
    }
    Button control(String value,int color,int fill,int edge,int radius,View.OnClickListener action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(value);b.setTextColor(color);b.setTextSize(16);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(dp(5),0,dp(5),0);
        b.setTypeface(Typeface.create("sans-serif-medium",0));b.setStateListAnimator(null);
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33ffffff),border(fill,edge,radius),null));
        b.setOnClickListener(action);return b;
    }
    Button action(String name,int icon,boolean primary,int top,View.OnClickListener cb){
        Button b=control(name,WHITE,primary?0xff0073c4:CLEAR,primary?0xff2188d3:0xff596472,6,cb);
        if(icon!=0){
            android.graphics.drawable.Drawable d=getDrawable(icon).mutate();
            d.setBounds(0,0,dp(21),dp(21));b.setCompoundDrawables(d,null,null,null);b.setCompoundDrawablePadding(dp(9));
            b.addOnLayoutChangeListener((v,l,t,r,bt,ol,ot,or,ob)->{
                int space=Math.max(dp(8),(r-l-dp(30)-Math.round(b.getPaint().measureText(b.getText().toString())))/2);
                if(b.getPaddingLeft()!=space)b.setPadding(space,0,Math.max(dp(4),space-dp(2)),0);
            });
        }
        add(b,top);b.setMinHeight(dp(51));return b;
    }
    Button round(String label,String desc,View.OnClickListener cb){
        Button b=control(label,INK,0x0affffff,0xff62738c,50,cb);
        b.setTextSize(26);b.setTypeface(Typeface.create("sans-serif-light",0));b.setContentDescription(desc);return b;
    }
    LinearLayout page(){
        LinearLayout l=group(LinearLayout.VERTICAL,0,0);l.setPadding(0,0,0,dp(20));pages.addView(l,-1,-2);return l;
    }
    void show(LinearLayout l){
        for(int i=0;i<pages.getChildCount();i++){
            View v=pages.getChildAt(i);v.setVisibility(v==l?View.VISIBLE:View.GONE);
        }
        scroll.scrollTo(0,0);scroll.post(()->scroll.scrollTo(0,0));
    }
    void back(){editing=null;show(home);render(null);}
    @Override public void onBackPressed(){
        if(home.getVisibility()!=View.VISIBLE)back();else super.onBackPressed();
    }
    void header(LinearLayout page,String label){
        body=page;
        LinearLayout top=group(LinearLayout.HORIZONTAL,12,2);add(top,0);
        if(page==home){
            top.addView(icon(R.drawable.v_menu,"Fahrzeug und Verbindung",v->{diagnostics();show(menu);}),dp(48),dp(48));
            top.addView(new Cockpit.Star(this),new LinearLayout.LayoutParams(0,dp(34),1));
            refresh=icon(R.drawable.v_refresh,"Messwerte aktualisieren",v->{
                Session s=Session.current;
                if(s==null)useUsb(true);
                else if(s.ready&&!s.busy&&!s.sampling)s.request(Wire.SAMPLE,24,40);
            });
            top.addView(refresh,dp(48),dp(48));
        }else{
            top.addView(icon(R.drawable.v_back,"Zurück",v->back()),dp(48),dp(48));
            TextView t=serif(label,26);center(t);cell(top,t,1);
            if(page==editor)top.addView(icon(R.drawable.v_info,"Hinweise",v->info()),dp(48),dp(48));
            else top.addView(new View(this),dp(48),dp(48));
        }
    }
    void inset(){LinearLayout inner=group(LinearLayout.VERTICAL,pad,0);add(inner,0);body=inner;}
    void info(){
        new AlertDialog.Builder(this).setTitle("Standheizung").setMessage("Den Ring ziehen oder mit + und − die Solltemperatur wählen. Die neue Heizdauer läuft ab Bestätigung. Der Messwert stammt vom Fühler der Heizung.\n\nNur im Freien und außerhalb von Tankstellen starten. Abgasweg freihalten. Die Heizung läuft unabhängig vom Sender weiter.").setPositiveButton("Schließen",null).show();
    }
    TextView reading(LinearLayout row,String name,boolean right){
        LinearLayout box=group(LinearLayout.VERTICAL,0,0);
        if(right)box.setPadding(dp(pad),0,0,0);
        cell(row,box,1);box.addView(text(name,13,MUTED));
        TextView t=text("–",41,INK);t.setTypeface(Typeface.create("sans-serif-light",0));t.setLetterSpacing(-.04f);
        t.setPadding(0,dp(4),0,0);single(t,20,41);box.addView(t,-1,dp(54));return t;
    }
    void number(TextView t,int n){
        String x=String.valueOf(n);
        android.text.SpannableString z=new android.text.SpannableString(x+" °C");
        z.setSpan(new android.text.style.RelativeSizeSpan(.64f),x.length(),z.length(),33);t.setText(z);
    }
    void cockpit(){
        header(home,"");
        TextView name=serif("Mein Vito",35);center(name);add(name,5);
        brand=title("W447 Kompakt",13,MUTED,5);center(brand);
        vehicle=new Cockpit.Stage(this);add(vehicle,0);
        LinearLayout radio=group(LinearLayout.HORIZONTAL,0,4);radio.setGravity(Gravity.CENTER);add(radio,0);
        bars=new Bars();radio.addView(bars,dp(15),dp(16));
        reception=text("LoRa  –",13,INK);reception.setPadding(dp(9),0,dp(13),0);radio.addView(reception);
        View divider=new View(this);divider.setBackgroundColor(EDGE);radio.addView(divider,dp(1),dp(14));
        linkSymbol=symbol(R.drawable.v_bt,BLUE);linkSymbol.setPadding(dp(12),0,dp(6),0);radio.addView(linkSymbol,dp(36),dp(18));
        transport=text("Offline",13,INK);radio.addView(transport);
        radio.setOnClickListener(v->{diagnostics();show(menu);});
        inset();
        LinearLayout titleRow=group(0,0,0);add(titleRow,20);
        TextView heading=serif("Standheizung",28);cell(titleRow,heading,1);
        warmth=symbol(R.drawable.v_heat,FIRE);titleRow.addView(warmth,dp(20),dp(20));
        state=text("–",14,MUTED);state.setPadding(dp(5),0,0,0);titleRow.addView(state);
        LinearLayout values=group(0,0,0);add(values,19);
        actual=reading(values,"Isttemperatur",false);
        divider=new View(this);divider.setBackgroundColor(0x35ffffff);values.addView(divider,dp(1),dp(72));
        target=reading(values,"Solltemperatur",true);
        LinearLayout timer=group(0,0,0);add(timer,18);cell(timer,text("Restzeit",15,INK),1);
        remaining=text("–",15,INK);timer.addView(remaining);
        countdown=new Cockpit.Line(this);add(countdown,7);countdown.getLayoutParams().height=dp(12);
        LinearLayout sensors=group(0,0,0);add(sensors,2);
        sensors.addView(symbol(R.drawable.v_battery,MUTED),dp(21),dp(21));
        voltage=text("– V",14,INK);voltage.setPadding(dp(7),0,dp(9),0);sensors.addView(voltage);
        divider=new View(this);divider.setBackgroundColor(EDGE);sensors.addView(divider,dp(1),dp(14));
        flame=text("Flamme –",14,INK);flame.setPadding(dp(10),0,0,0);cell(sensors,flame,1);
        TextView history=text("Verlauf",14,BLUE);history.setGravity(Gravity.CENTER_VERTICAL);sensors.addView(history,-2,dp(48));
        ImageView arrow=symbol(R.drawable.v_arrow,BLUE);sensors.addView(arrow,dp(16),dp(16));
        sensors.setOnClickListener(v->show(plots));history.setContentDescription("Messverlauf anzeigen");
        start=action("Temperatur und Zeit",R.drawable.v_tune,true,9,v->settings());
        stop=action("Heizung starten",R.drawable.v_power,false,12,v->{
            Session s=Session.current;if(s!=null&&s.active)stopDialog();else settings();
        });
        connection=action("Verbindung herstellen",0,false,12,v->connect());
        grant=action("USB erneut freigeben",0,false,12,v->{usbDeclined=false;useUsb(false);});
        status=title("",14,MUTED,11);center(status);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        lastReading=title("",12,0xff9aabbe,12);center(lastReading);lastReading.setLineSpacing(dp(3),1);
    }
    void accessories(){
        header(plots,"Verlauf");inset();
        plotTitle=title("",15,MUTED,19);
        chart=new Chart();add(chart,16);chart.getLayoutParams().height=dp(376);
        shortGaps=new Switch(this);shortGaps.setText("Lange Messpausen kürzen");shortGaps.setTextColor(INK);
        shortGaps.setChecked(true);shortGaps.setMinHeight(dp(48));add(shortGaps,10);
        shortGaps.setOnCheckedChangeListener((b,on)->chart.invalidate());
        title("Wo Messwerte fehlen, ist die Linie unterbrochen. Für eine maßstabsgetreue Zeitachse die Verkürzung ausschalten. Der Verlauf bleibt nur für diese Sitzung erhalten.",14,MUTED,9);
        header(menu,"Mein Vito");inset();
        TextView title=serif("Verbindung der App",24);add(title,20);
        routeStatus=title("",15,BLUE,10);
        radioRoute=control("LoRa über XIAO",WHITE,SOFT,EDGE,8,v->route(false));
        bleRoute=control("Bluetooth direkt",WHITE,SOFT,EDGE,8,v->route(true));
        choices(radioRoute,bleRoute);
        details=title("",14,MUTED,12);details.setLineSpacing(dp(4),1);
        line(20);title("Bluetooth am T114",19,INK,18);
        grantStatus=title("",15,MUTED,9);
        btOn=control("Aktivieren · 6 h",WHITE,SOFT,EDGE,8,v->changeBluetooth(true));
        btOff=control("Deaktivieren",WHITE,SOFT,EDGE,8,v->changeBluetooth(false));
        choices(btOn,btOff);
        repair=action("T114 neu koppeln",0,false,10,v->renew());
        title("Die Freigabe bleibt beim Wechsel zu LoRa bestehen.",14,MUTED,10);
        line(20);title("Aufnahme und Diagnose",19,INK,18);
        debugSwitch=new Switch(this);
        debugSwitch.setText("W-Bus-Debug");debugSwitch.setTextColor(INK);
        debugSwitch.setTextSize(17);debugSwitch.setMinHeight(dp(52));debugSwitch.setSwitchPadding(dp(12));
        debugSwitch.setOnClickListener(v->{
            Session s=Session.current;
            if(s==null)return;
            boolean requested=debugSwitch.isChecked();
            boolean radio=!s.direct();
            debugSwitch.setChecked(radio?s.radioRecording():s.capture.desired);
            if(!requested){s.requestCapture(false);return;}
            boolean ring=UpdateBundle.revision(s.remote)>=12;
            new AlertDialog.Builder(this).setTitle(ring?"W-Bus und LoRa aufzeichnen?":"W-Bus aufzeichnen?")
                .setMessage(radio?"Der XIAO startet die Aufnahme über LoRa. Sie läuft ohne Bluetooth und nach einem Neustart weiter, bis du sie ausschaltest. Der Busadapter bleibt wach und verbraucht Strom. Alte Daten werden überschrieben. Zum Download T114-Bluetooth aktivieren und „Bluetooth direkt“ wählen.":
                    UpdateBundle.revision(s.remote)>=13?"Der T114 zeichnet bis zum manuellen Ausschalten auf, auch nach Bluetooth-Abbruch und Neustart. Der Busadapter bleibt wach und verbraucht Strom. Alte Daten werden überschrieben. Die App holt neue Einträge bei direkter Verbindung als CSV ab.":
                    ring?"Der T114 speichert W-Bus und LoRa-Heizbefehle in einem 128-KiB-Ringspeicher. Alte Daten werden überschrieben. Die Aufnahme läuft auch nach dem Trennen bis zum Ende der Bluetooth-Freigabe weiter. Der Busadapter bleibt wach. Beim direkten Verbinden holt die App neue Daten automatisch als CSV ab.":
                    "Alle empfangenen Bytes und eigenen Sendungen werden mit Zeitstempel in einer CSV auf diesem Handy gespeichert. Der Busadapter bleibt wach. Die Aufnahme läuft auch bei gesperrtem Bildschirm und endet beim Trennen. Die Heizung bleibt bedienbar.")
                .setNegativeButton("Abbrechen",null).setPositiveButton("Aufzeichnen",(d,w)->{
                    if(s==Session.current&&radio!=s.direct())s.requestCapture(true);
                }).show();
        });
        add(debugSwitch,8);
        debugStatus=title("",14,MUTED,5);
        recordings=action("W-Bus- und LoRa-Mitschnitte",0,false,10,v->BusFiles.list(this));
        hours=action("Betriebsstunden lesen",0,false,10,v->{Session s=Session.current;if(s!=null)s.request(Wire.HOURS,24,40);});
        faults=action("Fehlerspeicher lesen",0,false,10,v->{Session s=Session.current;if(s!=null)s.request(Wire.ERRORS,24,40);});
        line(20);title("Einrichtung und Updates",19,INK,18);
        action("Gerätepaar über USB einrichten",0,true,17,v->UsbSetup.show(this));
        action("Firmware & Updates",0,true,17,v->UpdateFlow.show(this));
        pair=action("XIAO per USB koppeln",0,true,20,v->bluetooth.start());
        list=action("XIAO-Kopplungen verwalten",0,false,12,v->bluetooth.manage());
        emergency=action("Stopp anfordern",R.drawable.v_power,false,12,v->stopDialog());
        disconnect=action("Überwachung beenden",0,false,12,v->{if(Session.current!=null)connect();back();});
        line(25);title("Bei Hintergrundabbrüchen unter Xiaomi im Akkumenü „Keine Einschränkungen“ wählen. Zum Minimieren die Home-Taste verwenden.",14,MUTED,18);
        action("Android-App-Einstellungen",0,false,16,v->{
            try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));}
            catch(ActivityNotFoundException e){Toast.makeText(this,"Bitte Einstellungen → Apps öffnen",Toast.LENGTH_LONG).show();}
        });
        title("Nur beaufsichtigt im Freien testen. Die Heizung läuft unabhängig vom Sender weiter.",14,MUTED,20);
    }
    void buildEditor(){
        header(editor,"Standheizung");inset();
        FrameLayout ring=new FrameLayout(this);
        dial=new Cockpit.Dial(this,n->draft(n,draftTime));
        ring.addView(dial,new FrameLayout.LayoutParams(-1,-2));
        LinearLayout steps=group(0,0,0);steps.setGravity(Gravity.CENTER);
        steps.addView(round("−","Ein Grad weniger",v->draft(draftTemp-1,draftTime)),dp(48),dp(48));
        steps.addView(new View(this),dp(23),dp(1));
        steps.addView(round("+","Ein Grad mehr",v->draft(draftTemp+1,draftTime)),dp(48),dp(48));
        FrameLayout.LayoutParams layout=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        layout.bottomMargin=dp(21);ring.addView(steps,layout);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(Math.min(dp(342),getResources().getDisplayMetrics().widthPixels-2*dp(pad)),-2);
        rp.gravity=Gravity.CENTER_HORIZONTAL;rp.topMargin=dp(10);body.addView(ring,rp);
        line(12);add(serif("Heizdauer",25),19);
        LinearLayout m=group(0,0,0);add(m,15);
        m.addView(round("−","Fünf Minuten weniger",v->draft(draftTemp,draftTime-5)),dp(48),dp(48));
        minutesNow=text("",32,INK);minutesNow.setTypeface(Typeface.create("sans-serif-light",0));center(minutesNow);cell(m,minutesNow,1);
        m.addView(round("+","Fünf Minuten mehr",v->draft(draftTemp,draftTime+5)),dp(48),dp(48));
        LinearLayout quick=group(0,0,0);add(quick,16);
        for(int i=0;i<4;i++){
            int n=times[i];Button b=control(n+" min",INK,CLEAR,EDGE,6,v->draft(draftTemp,n));presets[i]=b;single(b,11,15);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(45),1);if(i>0)lp.leftMargin=dp(8);quick.addView(b,lp);
        }
        note=title("",14,MUTED,19);note.setLineSpacing(dp(4),1);
        apply=action("Heizung starten",0,true,17,v->confirmProfile());
        Button cancel=control("Abbrechen",BLUE,CLEAR,0,0,v->back());add(cancel,6);cancel.setMinHeight(dp(48));
    }
    private TextView note;
    void draft(int t,int m){
        draftTemp=DialScale.limit(t,35);draftTime=DialScale.limit(m,120);
        dial.set(draftTemp,present);minutesNow.setText(draftTime+" min");
        for(int i=0;i<4;i++){
            boolean on=draftTime==times[i];
            presets[i].setSelected(on);presets[i].setTextColor(on?0xff6dcaff:INK);
            presets[i].setBackground(border(on?0x440061a6:CLEAR,on?0xff39affc:0xff384451,6));
        }
    }
    void settings(){
        Session s=Session.current;
        if(s==null||!s.ready){
            editing=null;draft(chosenTemp,chosenTime);
            note.setText("Offline · Die Auswahl gilt für diese Ansicht. Zum Starten zuerst den XIAO verbinden.");
            apply.setText("Heizung starten");enable(apply,false);show(editor);return;
        }
        if(s.busy)return;
        enable(apply,true);editing=s;editId=s.connectionId();changing=s.active;
        draft(chosenTemp,chosenTime);
        apply.setText(changing?"Änderungen übernehmen":"Heizung starten");
        note.setText(changing?"Nach dem Bestätigen beginnt die gewählte Heizdauer von vorn.":"Erst nach deiner ausdrücklichen Bestätigung wird der Heizbefehl gesendet.");
        show(editor);
    }
    boolean validEdit(){
        Session s=editing;
        return s!=null&&s==Session.current&&Session.screen==this&&s.ready&&!s.busy&&s.connectionId()==editId&&s.active==changing;
    }
    void stale(){
        back();Toast.makeText(this,"Verbindung oder Heizstatus geändert. Bitte erneut prüfen.",Toast.LENGTH_LONG).show();
    }
    void confirmProfile(){
        if(!validEdit()){stale();return;}
        int t=draftTemp,m=draftTime;
        String note=editing.remote.startsWith("SIM-")?"USB-Simulation":"Nur im Freien und außerhalb von Tankstellen starten. Abgasweg freihalten.";
        new AlertDialog.Builder(this).setTitle(changing?"Heizdauer neu setzen?":"Heizung starten?")
            .setMessage(t+" °C für "+m+" Minuten.\n\n"+note)
            .setNegativeButton("Abbrechen",null)
            .setPositiveButton(changing?"Neu setzen":"Jetzt starten",(dialog,i)->{
                if(!validEdit()){stale();return;}
                chosenTemp=t;chosenTime=m;Session s=editing;
                s.request(changing?Wire.ADJUST:Wire.START,t,m);back();
            }).show();
    }
    void stopDialog(){
        Session s=Session.current;if(s==null||!s.ready)return;
        long id=s.connectionId();
        new AlertDialog.Builder(this).setTitle("Heizung stoppen?")
            .setMessage("Den eigenen Fernstart beenden? Der Nachlauf erfolgt automatisch.")
            .setPositiveButton("Stopp senden",(d,i)->{
                if(s!=Session.current||!s.ready||Session.screen!=this||s.connectionId()!=id){stale();return;}
                s.request(Wire.STOP,24,40);back();
            }).setNegativeButton("Abbrechen",null).show();
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        usb=getSystemService(UsbManager.class);
        IntentFilter f=new IntentFilter(PERMIT);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,f,RECEIVER_NOT_EXPORTED);else registerReceiver(receiver,f);
        ScrollView root=new ScrollView(this);root.setBackgroundColor(PAPER);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,w)->{
            android.graphics.Insets a=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(a.left,a.top,a.right,a.bottom);return w;});
        scroll=root;root.setFillViewport(true);
        FrameLayout holder=new FrameLayout(this);root.addView(holder);
        pages=new FrameLayout(this);
        int width=getResources().getDisplayMetrics().widthPixels;
        pad=width<dp(360)?16:23;
        holder.addView(pages,new FrameLayout.LayoutParams(Math.min(width,dp(510)),-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        home=page();editor=page();menu=page();plots=page();
        home.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff040508,PAPER,PAPER}));
        GradientDrawable shade=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff142437,PAPER});
        shade.setGradientType(GradientDrawable.RADIAL_GRADIENT);shade.setGradientRadius(dp(290));shade.setGradientCenter(.5f,.28f);
        editor.setBackground(shade);
        bluetooth=new Pairing(this);cockpit();accessories();buildEditor();show(home);
        setContentView(root);
        if(b!=null)saveLog=b.getString("exportCsv");
        releases.start();
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED)
            {permissionPending=true;requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},41);}
    }
    void showNotice(String message){status.setVisibility(View.VISIBLE);status.setText(message);}
    void connect(){
        if(Session.current!=null){bluetooth.cancel("");Session.current.end("Getrennt · Heizung bleibt unabhängig");return;}
        useUsb(true);
    }
    void useUsb(boolean fallback){
        if(UpdateFlow.usbRunning())return;
        if(UsbSetup.open||(Session.current!=null&&Session.current.direct()))return;
        if(pending!=null)return;
        if(fallback&&Session.current==null&&DirectLease.preferred(this)){
            if(DirectLease.restore(this)!=null){
                startForegroundService(new Intent(this,Session.class).putExtra("resumeDirect",true).putExtra("task",getTaskId()));return;
            }
        }
        if(fallback)usbDeclined=false;
        pending=null;
        for(UsbDevice d:usb.getDeviceList().values())if(Cdc.candidate(d)){
            if(pending!=null){pending=null;showNotice("Nur einen XIAO anschließen");return;}
            pending=d.getDeviceName();
        }
        if(pending==null){usbDeclined=false;if(fallback)bluetooth.connect();else if(Session.current!=null&&Session.current.recoveringUsb())showNotice("USB · XIAO wieder anschließen");return;}
        UsbDevice d=usb.getDeviceList().get(pending);
        if(d==null){pending=null;return;}
        if(usb.hasPermission(d)){open();return;}
        if(usbDeclined){pending=null;return;}
        usb.requestPermission(d,PendingIntent.getBroadcast(this,1,new Intent(PERMIT).setPackage(getPackageName()),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
    }
    void open(){
        if(UpdateFlow.usbRunning()){pending=null;return;}
        if(UsbSetup.open||(Session.current!=null&&Session.current.direct())){pending=null;return;}
        if(pending==null)return;
        if(Session.current!=null&&!Session.current.wireless){
            UsbDevice again=usb.getDeviceList().get(pending);
            if(Session.current.recoveringUsb())showNotice(again!=null&&usb.hasPermission(again)?"USB · prüfe XIAO …":"USB · Freigabe fehlt");
            pending=null;return;
        }
        UsbDevice d=usb.getDeviceList().get(pending);
        if(d!=null&&usb.hasPermission(d))startForegroundService(new Intent(this,Session.class).putExtra("port",pending).putExtra("task",getTaskId()));
        else {usbDeclined=true;showNotice("Keine USB-Freigabe");}
        pending=null;
    }
    void enable(View b,boolean on){b.setEnabled(on);b.setAlpha(on?1f:0.42f);}
    void clear(){
        actual.setText("–");target.setText("–");remaining.setText("–");
        voltage.setText("– V");flame.setText("Flamme –");
        countdown.setProgress(0);vehicle.showHeat(false);
    }
    void render(Wire.Result r){
        Session s=Session.current;
        boolean ready=s!=null&&s.ready,active=ready&&s.active;
        long now=SystemClock.elapsedRealtime();
        History.Point last=s==null?null:s.history.last();
        boolean any=last!=null,old=any&&s.history.old(now);
        if(ready&&r==null&&!s.busy&&!s.sampling)r=s.history.current(now);
        boolean measured=ready&&!old&&Monitoring.measured(r)&&r.active()==active;
        String label=Session.notice;
        boolean idle=ready&&!active&&((r!=null&&r.code==5)||label.startsWith("Kein eigener Fernstart")||label.equals("Stopp bestätigt"));
        if((measured&&r.active())||label.contains("\n")||label.equals("Kein eigener Fernstart")||label.equals("Bereit für USB oder Bluetooth"))label="";
        status.setVisibility(label.isEmpty()?View.GONE:View.VISIBLE);status.setText(label);
        state.setText(active?"Aktiv":idle?"Inaktiv":"–");state.setTextColor(active?FIRE:MUTED);
        warmth.setVisibility(active?View.VISIBLE:View.GONE);
        transport.setText(!ready?"Offline":s.direct()?"T114 BT":s.wireless?"XIAO BT":"USB-C");
        linkSymbol.setImageResource(ready&&!s.direct()&&!s.wireless?R.drawable.v_usb:R.drawable.v_bt);
        linkSymbol.setColorFilter(ready?BLUE:MUTED);
        int percent=ready?s.loRaPercent:-1;
        reception.setText(ready&&s.direct()?"BT direkt":percent<0?"LoRa –":"LoRa "+percent+" %");bars.set(percent);
        lastReading.setVisibility(any?View.VISIBLE:View.GONE);
        lastReading.setText(!any?"":(old?"Veralteter Messwert · ":"Letzte Messung um ")+s.history.timestamp()+" Uhr"+Monitoring.elapsedLabel(s.sampleMillis));
        plotTitle.setText(any?"Letzte Messung um "+s.history.timestamp()+" Uhr":"Noch keine Messwerte in dieser Sitzung.");
        chart.setVisibility(any?View.VISIBLE:View.GONE);chart.invalidate();
        shortGaps.setVisibility(any&&s.history.hasBreak?View.VISIBLE:View.GONE);
        grant.setVisibility(s!=null&&s.recoveringUsb()?View.VISIBLE:View.GONE);
        connection.setVisibility(s==null?View.VISIBLE:View.GONE);
        disconnect.setVisibility(s!=null?View.VISIBLE:View.GONE);
        emergency.setVisibility(ready?View.VISIBLE:View.GONE);
        stop.setVisibility(s==null?View.GONE:View.VISIBLE);
        enable(start,!UpdateFlow.running()&&(!ready||!s.busy));enable(stop,!UpdateFlow.running()&&ready&&(active||!s.busy));
        enable(refresh,!UpdateFlow.running()&&(s==null||(ready&&!s.busy&&!s.sampling)));
        if(UpdateFlow.running())enable(disconnect,false);else enable(disconnect,true);
        stop.setText(active?"Heizung stoppen":"Heizung starten");
        clear();
        vehicle.showHeat(active);
        if(active&&s.profileMinutes>0){
            chosenTemp=s.profileTarget;chosenTime=s.profileMinutes;
            long seconds=Math.max(0,(s.profileEnd-SystemClock.elapsedRealtime()+999)/1000);
            remaining.setText(((seconds+59)/60)+" min");
            countdown.setProgress(Math.min(1000,Math.round(seconds*1000f/(60*chosenTime))));
        }
        number(target,chosenTemp);
        present=any?((old||!measured)?"Zuletzt ":"Aktuell ")+last.temp+" °C":"Aktuell –";
        actual.setTextColor(old?0xff94a0ae:INK);
        if(any)number(actual,last.temp);
        if(measured){
            voltage.setText(String.format(Locale.GERMANY,"%.2f V",r.mv/1000f));
            flame.setText(r.flame<0?"Flamme –":r.flame==1?"Flamme an":"Flamme aus");
        }
        if(editor.getVisibility()==View.VISIBLE){
            dial.set(draftTemp,present);
            if(!validEdit()&&(editing!=null||ready)){
                enable(apply,false);note.setText("Status geändert. Zurückgehen und Einstellungen erneut öffnen.");
            }
        }
        diagnostics();
    }
    void diagnostics(){
        Session s=Session.current;
        boolean linked=s!=null&&s.ready;
        String infoLine="●  W447 Kompakt · "+(linked?"Verbunden":s==null?"Offline":"Verbinde …")+(linked&&s.remote.startsWith("SIM-")?" · SIM":"");
        android.text.SpannableString caption=new android.text.SpannableString(infoLine);
        caption.setSpan(new android.text.style.ForegroundColorSpan(linked?0xff6be0bc:MUTED),0,1,33);
        brand.setText(caption);
        Local.State info=s==null?null:s.local;
        boolean direct=s!=null&&s.direct();
        boolean can=linked&&!s.busy&&!s.sampling&&!UpdateFlow.running()&&!UpdateFlow.verifying();
        boolean radio=linked&&!direct&&UpdateBundle.revision(s.remote)>=13;
        boolean supported=direct&&linked&&UpdateBundle.revision(s.remote)>=11;
        debugSwitch.setVisibility(direct||radio?View.VISIBLE:View.GONE);
        debugSwitch.setText(radio?"W-Bus + LoRa · Aufnahme":supported&&UpdateBundle.revision(s.remote)>=12?"W-Bus + LoRa · Debug":"W-Bus-Debug");
        debugSwitch.setChecked(radio?s.radioRecording():direct&&s.capture.desired);
        debugSwitch.setEnabled(radio?can&&s.recorderState>=0&&s.recorderState<3:supported&&!s.capture.transition);
        debugStatus.setVisibility(direct||radio?View.VISIBLE:View.GONE);
        debugStatus.setText(radio?(s.radioRecording()?"T114 zeichnet auf · bis zum manuellen Ausschalten":
            s.recorderState==3?"T114 · Flashfehler":s.recorderState<0?"Aufnahmestatus ausstehend":
            "Ohne Zeitlimit · Download über T114 BT"):
            !supported?"Benötigt T114 direkt mit R11 oder neuer":
            s.capture.message.isEmpty()?"CSV pro Sitzung · auch bei gesperrtem Bildschirm":s.capture.message);
        recordings.setEnabled(!UpdateFlow.running());
        boolean returning=direct&&s.leaving();
        boolean switchable=switchingAllowed()&&(s==null||(!s.busy&&!returning));
        long left=direct?s.minutesLeft():DirectLease.minutes(this);
        boolean granted=left>0;
        selection(radioRoute,s!=null&&(!direct||returning),switchable&&(s==null||direct));
        selection(bleRoute,direct&&!returning,switchable&&!direct&&granted);
        routeStatus.setText(s==null?"Offline · XIAO für LoRa verbinden":returning?"Wechsle zu LoRa …":
            direct?(linked?"Bluetooth direkt · T114 verbunden":"Bluetooth direkt · verbinde …"):
            linked?"LoRa über XIAO · "+(s.wireless?"Handy per Bluetooth":"Handy per USB"):"LoRa · verbinde mit XIAO …");
        boolean supportedBT=linked&&(direct||UpdateBundle.revision(s.remote)>=10);
        String grant=granted?"Freigabe · noch ca. "+left+" min":"Keine gültige Freigabe auf diesem Handy";
        if(s!=null&&!s.bluetoothStatus.isEmpty()&&!direct&&(!s.grantConfirmed||granted))grant+="\n"+s.bluetoothStatus;
        if(!linked&&!direct)grant+="\nZum Aktivieren XIAO verbinden.";
        else if(linked&&!supportedBT)grant+="\nWarte auf T114 ab R10.";
        else if(linked&&s.sampling)grant+="\nMessung läuft …";
        grantStatus.setText(grant);
        enable(btOn,supportedBT&&can&&!direct&&!granted);
        enable(btOff,supportedBT&&can);
        enable(repair,switchable);
        if(direct&&!s.pinHint.isEmpty())routeStatus.setText("W447-T114 · PIN  "+s.pinHint);
        for(Button b:new Button[]{hours,faults}){b.setVisibility(direct?View.VISIBLE:View.GONE);b.setEnabled(can);}
        boolean available=!direct&&s!=null&&!s.wireless&&s.ready&&info!=null;
        pair.setVisibility(available?View.VISIBLE:View.GONE);list.setVisibility(available?View.VISIBLE:View.GONE);
        if(s==null){
            details.setText("LoRa nutzt den XIAO per USB oder Bluetooth. Für Bluetooth direkt ist eine T114-Freigabe nötig.");
            displayed=null;bluetooth.cancel("");return;
        }
        if(direct){
            details.setText(!s.pinHint.isEmpty()?"PIN im Android-Kopplungsdialog eingeben.":
                (linked?"T114 direkt · "+s.remote+"\nXIAO kann ausgeschaltet werden. Diagnose nur lesend.":"Verbinde direkt mit W447-T114 …"));
            return;
        }
        String path=s.wireless?"Bluetooth LE"+(s.rssi==0?"":" · "+s.rssi+" dBm"):"USB-C";
        details.setText("w447-webasto    /    "+path+"\nXIAO    "+(info==null?"–":info.version)+
            "\nAkku    "+(info==null?"–":info.battery)+"\nT114    "+s.remote+
            "\nLoRa am XIAO    "+s.signal+"\nDie Prozentzahl schätzt die Signalstärke des letzten Funkabschnitts."+(available?"\nKopplungen    "+Integer.bitCount(info.paired)+" von 4":""));
        if(!s.ready&&displayed!=null){displayed=null;bluetooth.cancel("");}
        if(displayed!=info&&available&&Session.screen==this){
            displayed=info;bluetooth.result(s,info);
            if(info.op==Local.REMOVE)Toast.makeText(this,info.outcome==5?"Kopplung entfernt":"Entfernen fehlgeschlagen",Toast.LENGTH_LONG).show();
        }
        if(!UpdateFlow.running()&&s.wireless&&pending==null&&Session.screen==this&&isResumedHere)useUsb(false);
    }
    private boolean isResumedHere,autoOpen,permissionPending;
    boolean updateVisible(){return isResumedHere&&!permissionPending&&pending==null;}
    private void tryOpening(){
        if(!isResumedHere||!autoOpen||pending!=null||permissionPending)return;
        autoOpen=false;
        if(UpdateFlow.usbRunning()||UsbFlasher.attached(usb))return;
        Session s=Session.current;
        if(s==null)useUsb(true);
        else s.opened();
    }
    void exportLog(String filename){
        saveLog=filename;
        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/csv")
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,filename),91);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putString("exportCsv",saveLog);
    }
    @Override protected void onActivityResult(int request,int status,Intent data){
        super.onActivityResult(request,status,data);
        if(request==91){
            if(status==RESULT_OK&&data!=null&&data.getData()!=null&&saveLog!=null)
                BusFiles.export(this,saveLog,data.getData());
            saveLog=null;
        }
        if(request==AppRelease.PERMISSION)releases.permissionReturned();
        if(request==82&&status==RESULT_OK&&data!=null&&data.getData()!=null)UpdateFlow.importUri(this,data.getData());
    }
    public void onRequestPermissionsResult(int code,String[] p,int[] grants){
        super.onRequestPermissionsResult(code,p,grants);
        if(code==41){permissionPending=false;tryOpening();return;}
        if(code==86){hint(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED?
            "Jetzt „Neue PIN“ wählen.":"Bluetooth-Freigabe fehlt.");return;}
        if(code!=43&&code!=44&&code!=85)return;
        if(grants.length==0)return;
        for(int g:grants)if(g!=PackageManager.PERMISSION_GRANTED){showNotice("Bluetooth-Freigabe fehlt");return;}
        if(code==85)route(true);else if(code==43)bluetooth.connect();else bluetooth.start();
    }
    protected void onStart(){super.onStart();Session.screen=this;autoOpen=pending==null;render(null);}
    protected void onPause(){isResumedHere=false;super.onPause();}
    protected void onResume(){super.onResume();isResumedHere=true;tryOpening();releases.resumed();if(pending!=null){UsbDevice d=usb.getDeviceList().get(pending);if(d==null)pending=null;else if(usb.hasPermission(d))open();}
        else if(Session.current!=null&&Session.current.wireless)useUsb(false);}
    protected void onStop(){if(Session.screen==this)Session.screen=null;super.onStop();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus)releases.foreground();
    }
    protected void onDestroy(){releases.close();UsbSetup.close(this);bluetooth.cancel("");unregisterReceiver(receiver);super.onDestroy();}
    final class Bars extends View {
        private int percent=-1;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Bars(){super(Home.this);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void set(int p){percent=p;invalidate();}
        protected void onDraw(Canvas c){
            float w=getWidth()/4f,h=getHeight();
            for(int i=0;i<4;i++){
                paint.setColor(percent>25*i?0xff43bcff:0x55607080);
                c.drawRoundRect(w*i,h*(3-i)*.23f,w*(i+.64f),h,w*.28f,w*.28f,paint);
            }
        }
    }
    final class Chart extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final java.text.SimpleDateFormat time=new java.text.SimpleDateFormat("HH:mm:ss",Locale.GERMANY);
        Chart(){
            super(Home.this);
            setContentDescription("Verlauf von Temperatur und Spannung. Unterbrechungen zeigen fehlende Messwerte.");
        }
        void label(Canvas c,String s,float x,float y,int size,int color,Paint.Align align){
            p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);p.setTextAlign(align);
            p.setTextSize(dp(size));c.drawText(s,x,y,p);
        }
        String value(int series,float v){
            return String.format(Locale.GERMANY,series==0?"%.0f °C":"%.2f V",v);
        }
        protected void onDraw(Canvas c){
            Session s=Session.current;
            if(s==null||s.history.last()==null||getWidth()<=dp(72))return;
            History h=s.history;
            int n=h.points.size();
            float[] positions=h.axis(shortGaps.isChecked());
            float x0=dp(16),x1=getWidth()-x0,w=x1-x0;
            for(int j=0;j<2;j++){
                float top=j*dp(194),bottom=top+dp(180),y0=top+dp(66),y1=top+dp(139);
                int color=j==0?0xffffac71:0xff59c7ff;
                p.setStyle(Paint.Style.FILL);p.setColor(CARD);p.setShader(null);
                c.drawRoundRect(0,top,getWidth(),bottom,dp(14),dp(14),p);
                float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
                for(History.Point d:h.points){lo=Math.min(lo,d.value(j));hi=Math.max(hi,d.value(j));}
                label(c,j==0?"Temperatur":"Spannung",x0,top+dp(25),16,INK,Paint.Align.LEFT);
                label(c,value(j,h.last().value(j)),x1,top+dp(25),17,color,Paint.Align.RIGHT);
                String range=hi==lo?(n==1?"Einzelmessung":"Konstant"):value(j,lo)+"  –  "+value(j,hi);
                label(c,range,x0,top+dp(45),12,MUTED,Paint.Align.LEFT);
                p.setStrokeWidth(dp(1));p.setColor(0x24b1c8de);
                for(int i=0;i<3;i++){float y=y0+(y1-y0)*i/2;c.drawLine(x0,y,x1,y,p);}
                float amplitude=hi-lo;
                Path trace=new Path(),shade=new Path();
                float prevX=0,startX=0,prevY=0,lastY=0;
                for(int i=0;i<n;i++){
                    History.Point point=h.points.get(i);
                    float x=x0+w*positions[i];
                    float y=amplitude==0?(y0+y1)/2:y1-(point.value(j)-lo)/amplitude*(y1-y0);
                    if(i==0||!point.join){
                        if(i!=0){
                            shade.lineTo(prevX,y1);shade.lineTo(startX,y1);shade.close();
                            // Leave the plot empty across the break. Mark just the ends.
                            p.setColor(color);c.drawCircle(prevX,prevY,dp(2),p);
                            if(x-prevX>=dp(14)){
                                float mid=(prevX+x)/2;
                                p.setColor(0xff718093);p.setStrokeWidth(dp(1));
                                for(int k=-2;k<=2;k+=4)c.drawLine(mid+dp(k-1),y1+dp(3),mid+dp(k+1),y1-dp(3),p);
                            }
                        }
                        startX=x;shade.moveTo(x,y1);shade.lineTo(x,y);trace.moveTo(x,y);
                        p.setColor(color);c.drawCircle(x,y,dp(2),p);
                    }else{shade.lineTo(x,y);trace.lineTo(x,y);}
                    prevX=x;prevY=lastY=y;
                }
                shade.lineTo(prevX,y1);shade.lineTo(startX,y1);shade.close();
                p.setColor(WHITE);
                p.setShader(new LinearGradient(0,y0,0,y1,(color&0xffffff)|0x2b000000,color&0xffffff,Shader.TileMode.CLAMP));
                c.drawPath(shade,p);p.setShader(null);
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(color);
                p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);c.drawPath(trace,p);
                p.setStyle(Paint.Style.FILL);p.setColor((color&0xffffff)|0x38000000);
                c.drawCircle(prevX,lastY,dp(7),p);p.setColor(color);c.drawCircle(prevX,lastY,dp(3),p);
                if(n>1){
                    label(c,time.format(new Date(h.points.get(0).wall)),x0,top+dp(165),11,MUTED,Paint.Align.LEFT);
                    label(c,h.timestamp(),x1,top+dp(165),11,MUTED,Paint.Align.RIGHT);
                }else label(c,h.timestamp(),(x0+x1)/2,top+dp(165),11,MUTED,Paint.Align.CENTER);
            }
        }
    }
}


