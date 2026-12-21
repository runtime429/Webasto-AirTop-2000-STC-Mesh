package de.vito.fernwaerme;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

// One owner (the direct-link worker) handles all disk I/O. Only the desired state comes from the UI.
final class WBusCapture {
    private static final DateTimeFormatter FILE=DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss",Locale.ROOT);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSXXX",Locale.ROOT);
    private static final String HEX="0123456789ABCDEF";
    private static final int START=1,STOP=2,RX=3,TX=4,HEARTBEAT=5;
    volatile boolean desired,recording,transition;
    volatile String message="";
    volatile String filename="";
    private BufferedWriter writer;
    private int id;
    private long anchor,base,previous,deadline,nextBeat,lastFlush,bytes,gaps,lastMs;
    private boolean stopping;
    private ZoneId zone;
    static boolean matches(byte[] b){
        return b!=null&&b.length>=17&&b.length<=81&&b[0]=='D'&&b[1]=='B'&&b[2]=='1'&&b[3]=='1';
    }
    boolean busy(){return desired||recording||transition;}
    synchronized void request(boolean value){
        if(transition||desired==value)return;
        desired=value;transition=true;
        message=value?"T114 wird um Mitschnitt gebeten …":"Mitschnitt wird beendet …";
    }
    private byte[] command(int op){
        return ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
            .put(new byte[]{'D','B','1','1'}).putInt(id).put((byte)op).array();
    }
    synchronized byte[] tick(File dir,long now,long wall){
        if(id==0){
            if(!desired)return null;
            id=ThreadLocalRandom.current().nextInt(1,Integer.MAX_VALUE);
            stopping=false;previous=-1;bytes=gaps=lastMs=0;
            deadline=now+6000;zone=ZoneId.systemDefault();
            filename=String.format(Locale.ROOT,"WBus_%s_%08x.csv",FILE.format(Instant.ofEpochMilli(wall).atZone(zone)),id);
            try{
                if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
                File target=new File(dir,filename);
                if(!target.createNewFile())throw new IOException();
                writer=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(target),StandardCharsets.UTF_8));
                writer.write("Zeit;Seit_Start_ms;T114_ms;Sequenz;Typ;Bytes;Hex;Fehlende_Pakete\n");
                writer.flush();lastFlush=now;
            }catch(IOException|SecurityException e){close("Datei konnte nicht angelegt werden");return null;}
            return command(START);
        }
        if(!desired&&!stopping){stopping=true;deadline=now+4000;return command(STOP);}
        if(now>=deadline){
            byte[] off=command(STOP);
            close("Keine Bestätigung · Aufnahme unvollständig");
            return off;
        }
        if(recording&&!stopping&&now>=nextBeat){
            nextBeat=now+5000;return command(HEARTBEAT);
        }
        if(writer!=null&&now-lastFlush>=1000){
            try{writer.flush();lastFlush=now;}catch(IOException e){diskFailure();}
        }
        return null;
    }
    private void diskFailure(){
        message="Schreibfehler · Aufnahme unvollständig";
        desired=false;transition=true;
        if(writer!=null)try{writer.close();}catch(IOException ignored){}
        writer=null;
    }
    synchronized void accept(byte[] b,long now,long wall){
        if(!matches(b)||id==0||writer==null)return;
        ByteBuffer data=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
        if(data.getInt(4)!=id)return;
        int kind=b[8]&255;
        if(kind<START||kind>HEARTBEAT||((kind==RX||kind==TX)!=(b.length>17)))return;
        long seq=Integer.toUnsignedLong(data.getInt(9)),stamp=Integer.toUnsignedLong(data.getInt(13));
        if(seq<=previous)return;
        if(!recording){
            if(kind!=START||seq!=0||stopping)return;
            base=stamp;anchor=wall;nextBeat=now+5000;
            recording=true;transition=false;
        }else if(kind==START)return;
        if(!stopping)deadline=now+14500;
        long gap=seq-previous-1;previous=seq;gaps+=gap;
        lastMs=(stamp-base)&0xffffffffL;
        String type=kind==RX?"RX":kind==TX?"TX":kind==START?"START":kind==STOP?"STOP":"BLE";
        StringBuilder hex=new StringBuilder();
        for(int i=17;i<b.length;i++){
            int n=b[i]&255;
            if(i!=17)hex.append(' ');
            hex.append(HEX.charAt(n>>4)).append(HEX.charAt(n&15));
        }
        bytes+=b.length-17;
        try{
            if(kind!=HEARTBEAT||gap!=0)
                writer.write(TIME.format(Instant.ofEpochMilli(anchor+lastMs).atZone(zone))+";"+lastMs+";"+stamp+";"+seq+";"+
                    type+";"+(b.length-17)+";"+hex+";"+gap+"\n");
            if(kind==STOP){close("Gespeichert");return;}
            if(!stopping)message="Aufnahme · "+bytes+" Bytes"+(gaps==0?"":" · "+gaps+" fehlende Pakete");
        }catch(IOException e){diskFailure();}
    }
    synchronized void close(String reason){
        if(id!=0){
            if(writer==null&&message.startsWith("Schreibfehler"))reason=message;
            if(writer!=null){
                try(BufferedWriter out=writer){
                    if(!reason.equals("Gespeichert"))out.write(TIME.format(ZonedDateTime.now(zone))+";;;;ABBRUCH;0;;\n");
                }catch(IOException e){reason="Schreibfehler · Aufnahme unvollständig";}
            }
            message=reason+" · "+bytes+" Bytes"+(gaps>0?" · "+gaps+" fehlende Pakete":"");
        }
        writer=null;id=0;recording=desired=transition=stopping=false;filename="";
    }
}
