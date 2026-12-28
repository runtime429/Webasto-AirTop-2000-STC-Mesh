package de.vito.fernwaerme;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class AppRelease {
    static final int PERMISSION=87;
    private final Home h;
    private String current;
    private boolean closed,checking,downloading,waitingForPermission,readyToInstall;
    private ApkAsset pending,verified;
    private AlertDialog progress;
    private Button manual,updateButton;
    private long waitUntil;
    private boolean retryPending;
    AppRelease(Home h){this.h=h;}

    static final class Catalog {
        ApkAsset apk;
        int revision;
        String firmware;
    }
    static volatile int availableFirmware;
    static Catalog catalog()throws Exception{
        URL url=new URL("https://api.github.com/repos/"+ApkAsset.REPO+"/releases?per_page=30");
        HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept","application/vnd.github+json");
        c.setRequestProperty("User-Agent","AirTop-Mesh-Android");
        c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setUseCaches(false);
        try{
            if(c.getResponseCode()!=200)throw new IOException();
            JSONArray rows=new JSONArray(new String(UpdateBundle.read(c.getInputStream(),2000000),StandardCharsets.UTF_8));
            Catalog found=new Catalog();
            for(int i=0;i<rows.length();i++){
                JSONObject release=rows.getJSONObject(i);
                if(release.optBoolean("draft",true)||release.optBoolean("prerelease",true))continue;
                JSONArray assets=release.getJSONArray("assets");
                for(int k=0;k<assets.length();k++){
                    JSONObject file=assets.getJSONObject(k);
                    int r=ReleaseDownload.firmwareRevision(false,false,release.optString("tag_name"),
                        file.optString("state"),file.optString("name"),file.optString("browser_download_url"),file.optLong("size"));
                    if(r>found.revision){found.revision=r;found.firmware=file.getString("browser_download_url");}
                    found.apk=ApkAsset.choose(found.apk,false,false,release.optString("tag_name"),
                        file.optString("state"),file.optString("name"),file.optString("browser_download_url"),
                        file.optString("digest"),file.optLong("size"));
                }
            }
            availableFirmware=found.revision;
            return found;
        }finally{c.disconnect();}
    }
    void start(){
        try{current=h.getPackageManager().getPackageInfo(h.getPackageName(),0).versionName;}
        catch(Exception e){return;}
        check(null);
    }
    static void bind(Home h,Button b){
        AppRelease r=h.releases;
        r.updateButton=b;
        r.label();
        b.setOnClickListener(v->{
            if(r.verified!=null&&!r.downloading&&!r.waitingForPermission){
                r.readyToInstall=false;
                r.download(r.verified,true);
            }else r.check(b);
        });
    }
    private void label(){
        if(updateButton==null)return;
        updateButton.setEnabled(!checking&&!downloading&&!waitingForPermission);
        updateButton.setText(checking?"GitHub-Releases werden geprüft …":downloading?"APK wird geladen und geprüft …":
            verified!=null?"Geprüfte APK installieren · "+verified.name:"Android-App "+current+" · Update suchen");
    }
    private void note(String text){Toast.makeText(h,text,Toast.LENGTH_LONG).show();}
    private boolean gone(){return closed||h.isFinishing()||h.isDestroyed();}
    // Download does not interrupt the session. Only the installer may replace the running app.
    private String installHold(){
        Session s=Session.current;
        if(UpdateFlow.running()||UpdateFlow.verifying())return "Geräteupdate und Versionsprüfung abwarten.";
        if(UsbSetup.open)return "USB-Einrichtung zuerst abschließen.";
        if(s==null)return null;
        if(s.active)return "Heizbetrieb und Nachlauf abwarten.";
        if(s.capture.busy())return "Direkte Aufnahme zuerst beenden.";
        if(s.busy)return "Laufenden Gerätebefehl abwarten.";
        if(!s.ready)return "Verbindungsaufbau abwarten oder die Überwachung beenden.";
        return null;
    }
    private void check(Button button){
        if(downloading||waitingForPermission||readyToInstall){note("Update läuft bereits");return;}
        if(button!=null){
            manual=button;button.setEnabled(false);button.setText("GitHub-Releases werden geprüft …");
        }
        if(checking)return;
        checking=true;label();
        new Thread(()->{
            try{ApkAsset asset=catalog().apk;h.runOnUiThread(()->checked(asset,true));}
            catch(Exception e){h.runOnUiThread(()->checked(null,false));}
        },"AirTop-Release").start();
    }
    private void checked(ApkAsset asset,boolean ok){
        checking=false;
        if(gone())return;
        Button b=manual;manual=null;
        label();
        pending=null;
        if(!ok||asset==null||!asset.newer(current)){
            if(b!=null)note(!ok?"GitHub-Abfrage fehlgeschlagen":asset==null?
                "Keine stabile APK mit Prüfsumme verfügbar":"Android-App "+current+" ist aktuell");
            return;
        }
        pending=asset;
        if(b!=null&&b.isShown()&&h.updateVisible()){
            pending=null;
            new AlertDialog.Builder(h).setTitle("Neue Android-App verfügbar")
                .setMessage("Installiert   "+current+"\nVerfügbar   "+asset.name+
                    "\n\nDer Download lässt die Verbindung bestehen. Erst die Installation trennt sie.")
                .setNegativeButton("Später",null).setPositiveButton("Jetzt laden",(d,w)->download(asset,true)).show();
        }else foreground();
    }
    void foreground(){
        if(gone()||!h.updateVisible()||!h.hasWindowFocus())return;
        if(readyToInstall){tryInstall();return;}
        if(pending==null)return;
        ApkAsset asset=pending;pending=null;
        download(asset,false);
    }
    void resumed(){
        if(readyToInstall&&!waitingForPermission)h.getWindow().getDecorView().post(this::tryInstall);
    }
    private void tryInstall(){
        if(!readyToInstall||gone()||!h.updateVisible())return;
        Session s=Session.current;
        if(s!=null&&!s.active&&(!s.ready||s.busy)&&android.os.SystemClock.elapsedRealtime()<waitUntil){
            if(!retryPending){
                retryPending=true;
                h.getWindow().getDecorView().postDelayed(()->{retryPending=false;foreground();},500);
            }
            return;
        }
        install();
    }
    private void download(ApkAsset asset,boolean manualRequest){
        if(gone()||downloading)return;
        downloading=true;label();
        AlertDialog box=new AlertDialog.Builder(h).setTitle("Neue Android-App verfügbar")
            .setMessage("Installiert   "+current+"\nNeu   "+asset.name+
                "\n\nAPK wird geladen und geprüft. Erst die Installation trennt die Verbindung. Mit „Später“ bleibt die APK für später bereit.")
            .setNegativeButton("Später",null).show();
        progress=box;
        new Thread(()->{
            boolean ok=false;
            try{fetch(h.getApplicationContext(),asset);ok=true;}catch(Exception ignored){}
            final boolean success=ok;
            h.runOnUiThread(()->{
                downloading=false;
                if(gone())return;
                boolean proceed=box.isShowing();
                if(proceed)box.dismiss();
                progress=null;
                verified=success?asset:null;label();
                if(!success){note("Download oder Signaturprüfung fehlgeschlagen. Die bisherige App bleibt installiert.");return;}
                if(!proceed||!h.updateVisible()){
                    note("APK geprüft · unter Firmware & Updates installieren");return;
                }
                readyToInstall=true;
                // The manual update dialog owns the focus, not the Home activity.
                if(manualRequest)install();
                else{
                    waitUntil=android.os.SystemClock.elapsedRealtime()+15000;
                    foreground();
                }
            });
        },"AirTop-Download").start();
    }
    private static long code(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }
    private static Signature[] signers(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?p.signingInfo.getApkContentsSigners():p.signatures;
    }
    private static synchronized void fetch(Context context,ApkAsset asset)throws Exception{
        byte[] raw=asset.obtain(ApkProvider.file(context),ReleaseDownload::fetch);
        File tmp=File.createTempFile("verified-", ".apk",context.getCacheDir());
        try{
            try(FileOutputStream file=new FileOutputStream(tmp)){file.write(raw);file.getFD().sync();}
            PackageManager pm=context.getPackageManager();
            int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
            PackageInfo old=pm.getPackageInfo(context.getPackageName(),flags);
            PackageInfo fresh=pm.getPackageArchiveInfo(tmp.getAbsolutePath(),flags);
            if(fresh==null||!old.packageName.equals(fresh.packageName)||code(fresh)<=code(old)||
               !asset.newer(old.versionName)||fresh.versionName==null||
               ApkVersion.installed(fresh.versionName)!=asset.version||
               signers(old)==null||signers(old).length==0||!Arrays.equals(signers(old),signers(fresh)))throw new IOException();
            java.nio.file.Files.move(tmp.toPath(),ApkProvider.file(context).toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        }finally{tmp.delete();}
    }
    private void install(){
        readyToInstall=false;
        String hold=installHold();
        if(hold!=null){
            new AlertDialog.Builder(h).setTitle("APK geladen und geprüft")
                .setMessage(hold+"\n\nDanach unter „Firmware & Updates“ auf „Geprüfte APK installieren“ tippen.")
                .setPositiveButton("OK",null).show();
            return;
        }
        try{
            if(!h.getPackageManager().canRequestPackageInstalls()){
                new AlertDialog.Builder(h).setTitle("Installation erlauben")
                    .setMessage("Erlaube dieser App in Android einmalig, Updates aus dieser Quelle zu installieren. Kehre anschließend zur App zurück.")
                    .setNegativeButton("Später",null).setPositiveButton("Einstellungen",(d,w)->{
                        try{
                            waitingForPermission=true;label();
                            h.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:"+h.getPackageName())),PERMISSION);
                        }catch(RuntimeException e){waitingForPermission=false;label();note("Android-Einstellungen nicht verfügbar");}
                    }).show();
                return;
            }
            h.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(ApkProvider.URI,ApkProvider.TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){note("Android-Installation nicht verfügbar");}
    }
    void permissionReturned(){
        if(!waitingForPermission)return;
        waitingForPermission=false;label();
        if(h.getPackageManager().canRequestPackageInstalls()){
            readyToInstall=true;waitUntil=0;h.getWindow().getDecorView().post(this::tryInstall);
        }else note("Installation zurückgestellt");
    }
    void close(){
        closed=true;
        if(progress!=null)progress.dismiss();
    }
}
