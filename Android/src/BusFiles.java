package de.vito.fernwaerme;

import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.widget.Toast;
import java.io.*;
import java.util.*;

final class BusFiles {
    private static boolean valid(String name){
        return name!=null&&name.matches("WBus_[0-9_-]+_[a-f0-9]{8}\\.csv");
    }
    private static boolean open(String name){
        Session s=Session.current;
        return s!=null&&name.equals(s.capture.filename);
    }
    static void list(Home h){
        File[] files=Session.logDirectory(h).listFiles(f->valid(f.getName())&&f.isFile());
        if(files==null||files.length==0){
            new AlertDialog.Builder(h).setTitle("W-Bus- und LoRa-Mitschnitte")
                .setMessage("Noch keine Aufnahme. Den T114 direkt verbinden und Debug einschalten. Die CSV-Dateien bleiben im privaten App-Speicher. Vor einer Deinstallation die gewünschten Dateien exportieren.")
                .setPositiveButton("Schließen",null).show();
            return;
        }
        Arrays.sort(files,(a,b)->b.getName().compareTo(a.getName()));
        String[] labels=new String[files.length];
        for(int i=0;i<files.length;i++){
            File f=files[i];String name=f.getName();
            labels[i]=name.substring(5,15)+"   "+name.substring(16,24).replace('-',':')+
                "   ·   "+(open(name)?"REC":(f.length()+1023)/1024+" KB");
        }
        new AlertDialog.Builder(h).setTitle("W-Bus- und LoRa-Mitschnitte · "+files.length)
            .setItems(labels,(d,i)->{
                File f=files[i];String name=f.getName();
                if(open(name)){Toast.makeText(h,"Bitte zuerst die Aufnahme beenden",Toast.LENGTH_LONG).show();return;}
                new AlertDialog.Builder(h).setTitle("CSV-Datei").setMessage(name+"\n\nIm privaten App-Speicher auf diesem Handy gespeichert.")
                    .setPositiveButton("Speichern unter …",(box,w)->h.exportLog(name))
                    .setNeutralButton("Löschen",(box,w)->new AlertDialog.Builder(h).setTitle("Datei endgültig löschen?")
                        .setMessage(name).setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(ask,y)->{
                            if(!open(name)&&f.delete())list(h);
                            else Toast.makeText(h,"Löschen fehlgeschlagen",Toast.LENGTH_LONG).show();
                        }).show())
                    .setNegativeButton("Schließen",null).show();
            }).setNegativeButton("Schließen",null).show();
    }
    static void export(Home home,String name,Uri uri){
        if(!valid(name)||open(name)||!"content".equals(uri.getScheme()))return;
        Context c=home.getApplicationContext();
        new Thread(()->{
            boolean ok=false;
            try(InputStream in=new FileInputStream(new File(Session.logDirectory(c),name));
                OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();
                byte[] b=new byte[16384];int n;
                while((n=in.read(b))!=-1)out.write(b,0,n);
                out.flush();ok=true;
            }catch(IOException|RuntimeException ex){ok=false;}
            String result=ok?"CSV exportiert":"Export fehlgeschlagen · Original bleibt gespeichert";
            home.runOnUiThread(()->Toast.makeText(c,result,Toast.LENGTH_LONG).show());
        },"WBus-Export").start();
    }
}
