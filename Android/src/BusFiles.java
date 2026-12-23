package de.vito.fernwaerme;

import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.widget.Toast;
import java.io.*;
import java.util.*;

final class BusFiles {
    private static boolean valid(String name){
        return WBusArchive.csvName(name);
    }
    private static boolean open(String name){
        Session s=Session.current;
        return s!=null&&name.equals(s.capture.filename);
    }
    static void list(Home h){
        File[] files=Session.logDirectory(h).listFiles(f->valid(f.getName())&&f.isFile());
        if(files==null||files.length==0){
            new AlertDialog.Builder(h).setTitle("W-Bus- und LoRa-Mitschnitte")
                .setMessage("Noch keine CSV auf diesem Handy. Für den Download den T114 direkt über Bluetooth verbinden. Die CSV-Dateien bleiben im privaten App-Speicher. Vor einer Deinstallation die gewünschten Dateien exportieren.")
                .setPositiveButton("Schließen",null).show();
            return;
        }
        Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        String[] labels=new String[files.length];
        for(int i=0;i<files.length;i++){
            File f=files[i];String name=f.getName();
            String label=name.startsWith("WBus_ohne_Uhrzeit_")?"Ohne Uhrzeit · "+name.substring(name.length()-12,name.length()-4):
                name.substring(5,15)+"   "+name.substring(16,24).replace('-',':');
            labels[i]=label+
                "   ·   "+(open(name)?"REC":(f.length()+1023)/1024+" KB");
        }
        new AlertDialog.Builder(h).setTitle("W-Bus- und LoRa-Mitschnitte · "+files.length)
            .setItems(labels,(d,i)->{
                File f=files[i];String name=f.getName();
                AlertDialog.Builder dialog=new AlertDialog.Builder(h).setTitle("CSV-Datei")
                    .setMessage(name+"\n\n"+(open(name)?"Exportiert den bisher gespeicherten Stand. Die Aufnahme läuft weiter.":"Im privaten App-Speicher auf diesem Handy gespeichert."))
                    .setPositiveButton("Speichern unter …",(box,w)->h.exportLog(name));
                if(!open(name))dialog.setNeutralButton("Löschen",(box,w)->new AlertDialog.Builder(h).setTitle("Datei endgültig löschen?")
                        .setMessage(name).setNegativeButton("Abbrechen",null).setPositiveButton("Löschen",(ask,y)->{
                            if(!open(name)&&f.delete())list(h);
                            else Toast.makeText(h,"Löschen fehlgeschlagen",Toast.LENGTH_LONG).show();
                        }).show());
                dialog.setNegativeButton("Schließen",null).show();
            }).setNegativeButton("Schließen",null).show();
    }
    static void export(Home home,String name,Uri uri){
        if(!valid(name)||!"content".equals(uri.getScheme()))return;
        Context c=home.getApplicationContext();
        new Thread(()->{
            boolean ok=false;
            try(RandomAccessFile in=new RandomAccessFile(new File(Session.logDirectory(c),name),"r");
                OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();
                WBusArchive.exportRows(in,out);
                out.flush();ok=true;
            }catch(IOException|RuntimeException ex){ok=false;}
            String result=ok?"CSV exportiert":"Export fehlgeschlagen · Original bleibt gespeichert";
            home.runOnUiThread(()->Toast.makeText(c,result,Toast.LENGTH_LONG).show());
        },"WBus-Export").start();
    }
}
