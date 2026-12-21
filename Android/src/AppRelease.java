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
    private ApkAsset pending;
    private AlertDialog progress;
    private Button manual;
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
        b.setText("Android-App "+h.releases.current+" · Update suchen");
        b.setOnClickListener(v->h.releases.check(b));
    }
    private void note(String text){Toast.makeText(h,text,Toast.LENGTH_LONG).show();}
    private boolean gone(){return closed||h.isFinishing()||h.isDestroyed();}
    private boolean blocked(){
        Session s=Session.current;
        return UsbSetup.open||UpdateFlow.running()||UpdateFlow.verifying()||
            (s!=null&&(s.active||s.busy||s.capture.busy()||!s.ready));
    }
    private void check(Button button){
        if(downloading||waitingForPermission||readyToInstall){note("Update läuft bereits");return;}
        if(button!=null){
            manual=button;button.setEnabled(false);button.setText("GitHub-Releases werden geprüft …");
        }
        if(checking)return;
        checking=true;
        new Thread(()->{
            try{ApkAsset asset=catalog().apk;h.runOnUiThread(()->checked(asset,true));}
            catch(Exception e){h.runOnUiThread(()->checked(null,false));}
        },"AirTop-Release").start();
    }
    private void checked(ApkAsset asset,boolean ok){
        checking=false;
        if(gone())return;
        Button b=manual;manual=null;
        if(b!=null){bind(h,b);b.setEnabled(true);}
        pending=null;
        if(!ok||asset==null||!asset.newer(current)){
            if(b!=null)note(!ok?"GitHub-Abfrage fehlgeschlagen":asset==null?
                "Keine stabile APK mit Prüfsumme verfügbar":"Android-App "+current+" ist aktuell");
            return;
        }
        pending=asset;
        waitUntil=android.os.SystemClock.elapsedRealtime()+15000;
        if(b!=null&&b.isShown()&&h.updateVisible())offer(false);
        else foreground();
    }
    void foreground(){
        if(gone()||!h.updateVisible()||!h.hasWindowFocus())return;
        if(readyToInstall){install();return;}
        if(pending==null||UsbSetup.open)return;
        Session session=Session.current;
        if(session!=null&&!session.active&&(!session.ready||session.busy)
            &&android.os.SystemClock.elapsedRealtime()<waitUntil){
            if(!retryPending){
                retryPending=true;
                h.getWindow().getDecorView().postDelayed(()->{retryPending=false;foreground();},500);
            }
            return;
        }
        offer(true);
    }
    private void offer(boolean automatic){
        ApkAsset asset=pending;pending=null;
        if(blocked()){
            note("Neue App verfügbar · "+asset.name+"\nNach dem laufenden Vorgang unter Firmware & Updates installieren.");
            return;
        }
        if(automatic){download(asset);return;}
        new AlertDialog.Builder(h).setTitle("Neue Android-App verfügbar")
            .setMessage("Installiert   "+current+"\nVerfügbar   "+asset.name+"\n\nBeim Update wird die Verbindung getrennt.")
            .setNegativeButton("Später",null).setPositiveButton("Jetzt aktualisieren",(d,w)->download(asset)).show();
    }
    private void download(ApkAsset asset){
        if(gone()||downloading)return;
        if(blocked()){note("Bitte laufenden Vorgang zuerst beenden.");return;}
        downloading=true;
        AlertDialog box=new AlertDialog.Builder(h).setTitle("Neue Android-App verfügbar")
            .setMessage("Installiert   "+current+"\nNeu   "+asset.name+
                "\n\nDie App wird von GitHub geladen und geprüft. Android öffnet anschließend die Installation. Das Update trennt die Verbindung.")
            .setNegativeButton("Später",null).show();
        progress=box;
        new Thread(()->{
            boolean ok=false;
            try{fetch(h.getApplicationContext(),asset);ok=true;}catch(Exception ignored){}
            final boolean verified=ok;
            h.runOnUiThread(()->{
                downloading=false;
                if(gone()||!box.isShowing())return;
                box.dismiss();progress=null;
                if(!verified){note("Download oder Signaturprüfung fehlgeschlagen. Die bisherige App bleibt installiert.");return;}
                if(!h.updateVisible()||blocked()){note("Installation zurückgestellt · unter Firmware & Updates erneut abrufen");return;}
                readyToInstall=true;
                foreground();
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
        byte[] raw=ReleaseDownload.fetch(asset.url,asset.size);
        asset.check(raw);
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
               signers(old)==null||signers(old).length==0||!Arrays.equals(signers(old),signers(fresh))||
               !tmp.renameTo(ApkProvider.file(context)))throw new IOException();
        }finally{tmp.delete();}
    }
    private void install(){
        readyToInstall=false;
        if(blocked()){note("Installation zurückgestellt · laufenden Vorgang beenden");return;}
        try{
            if(!h.getPackageManager().canRequestPackageInstalls()){
                new AlertDialog.Builder(h).setTitle("Installation erlauben")
                    .setMessage("Erlaube dieser App in Android einmalig, Updates aus dieser Quelle zu installieren. Kehre anschließend zur App zurück.")
                    .setNegativeButton("Später",null).setPositiveButton("Einstellungen",(d,w)->{
                        try{
                            waitingForPermission=true;
                            h.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:"+h.getPackageName())),PERMISSION);
                        }catch(RuntimeException e){waitingForPermission=false;note("Android-Einstellungen nicht verfügbar");}
                    }).show();
                return;
            }
            h.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(ApkProvider.URI,ApkProvider.TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){note("Android-Installation nicht verfügbar");}
    }
    void permissionReturned(){
        if(!waitingForPermission)return;
        waitingForPermission=false;
        if(h.getPackageManager().canRequestPackageInstalls()){
            readyToInstall=true;h.getWindow().getDecorView().post(this::foreground);
        }else note("Installation zurückgestellt");
    }
    void close(){
        closed=true;
        if(progress!=null)progress.dismiss();
    }
}
