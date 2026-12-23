package de.vito.fernwaerme;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

// R12. Pull bounded batches on a verified direct link. No archive traffic on LoRa.
final class WBusArchive {
    private static final DateTimeFormatter FILE=DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss",Locale.ROOT);
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSXXX",Locale.ROOT);
    private static final String HEX="0123456789ABCDEF";
    private final WBusCapture view;
    private final File dir,position;
    private final ZoneId zone=ZoneId.systemDefault();
    private int token,active,requestId,operation,count;
    private long cursor,total,until,due,started,bytes,missing,gap;
    private boolean connected,waiting,flashError,failed;
    private BufferedWriter file;
    private String current="";
    private final boolean persistent;
    WBusArchive(File folder,String peer,WBusCapture display){this(folder,peer,display,false);}
    WBusArchive(File folder,String peer,WBusCapture display,boolean persistent){
        this.persistent=persistent;
        view=display;dir=folder;
        position=new File(dir,".next-"+peer.replaceAll("[^A-Fa-f0-9]",""));
        view.transition=true;view.message="Prüfe T114-Ringspeicher …";
        try(DataInputStream in=new DataInputStream(new FileInputStream(position))){
            long saved=in.readLong();if(saved>0&&saved<=0xffffffffL)cursor=saved;
        }catch(IOException ignored){}
    }
    static boolean csvName(String name){
        return name!=null&&name.matches("WBus_(?:[0-9]{4}-[0-9]{2}-[0-9]{2}_[0-9]{2}-[0-9]{2}-[0-9]{2}|ohne_Uhrzeit)_[a-f0-9]{8}\\.csv");
    }
    // Snapshot only complete rows already on disk, even while the logger is appending.
    static void exportRows(RandomAccessFile in,OutputStream out)throws IOException{
        long end=in.length();
        while(end>0){
            in.seek(end-1);
            if(in.read()=='\n')break;
            --end;
        }
        if(end==0)throw new IOException();
        in.seek(0);
        byte[] chunk=new byte[16384];
        while(end>0){
            int n=(int)Math.min(chunk.length,end);
            in.readFully(chunk,0,n);out.write(chunk,0,n);end-=n;
        }
    }
    static boolean matches(byte[] b){
        return b!=null&&b.length>=27&&b.length<=93&&b[0]=='R'&&b[1]=='G'&&b[2]=='1'&&b[3]=='2';
    }
    private static int fresh(){return ThreadLocalRandom.current().nextInt(1,Integer.MAX_VALUE);}
    private static long u32(ByteBuffer b,int at){return Integer.toUnsignedLong(b.getInt(at));}
    private void state(){
        view.message=(flashError?"Flashfehler · ":failed?"CSV-Schreibfehler · ":"")+
           (active!=0?"T114 zeichnet auf":"Aufnahme aus")+
           (cursor<total?" · noch "+(total-cursor)+" Blöcke":" · "+bytes+" W-Bus-Bytes übernommen")+
           (missing==0?"":" · "+missing+" Blöcke fehlen");
    }
    byte[] tick(long now,long wall){
        boolean change=connected&&view.transition;
        if(waiting&&now<until&&(!change||(operation!=1&&count<0)))return null;
        if(!change&&!waiting&&now<due)return null;
        if(waiting&&now>=until){
            view.message="Ringspeicher · Antwort ausstehend";
            if(connected){view.transition=false;view.desired=active!=0;}
        }
        int op=1;
        if(connected&&view.transition){
            if(view.desired&&active==0&&!flashError&&!failed){
                op=2;requestId=fresh();started=wall;
            }else if(!view.desired&&active!=0){op=3;requestId=active;}
            else{view.transition=false;view.desired=active!=0;state();}
        }
        operation=op;
        token=fresh();count=-1;waiting=true;until=now+2400;
        return ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).put(new byte[]{'R','G','1','2'})
            .putInt(token).put((byte)op).putInt((int)(failed?total:cursor)).putInt(requestId).putLong(started).put((byte)(persistent?13:0)).array();
    }
    private void closeFile()throws IOException{
        BufferedWriter out=file;file=null;current="";view.filename="";
        if(out!=null)out.close();
    }
    private void checkpoint()throws IOException{
        if(file!=null)file.flush();
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        File tmp=new File(dir,position.getName()+".tmp");
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(tmp))){out.writeLong(cursor);}
        Files.move(tmp.toPath(),position.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    // A previous process may have flushed rows just before replacing the cursor.
    private long tail(File target)throws IOException{
        try(RandomAccessFile f=new RandomAccessFile(target,"rw")){
            long len=f.length();
            if(len==0)return 0;
            long from=Math.max(0,len-1024);
            byte[] buf=new byte[(int)(len-from)];f.seek(from);f.readFully(buf);
            int i=buf.length-1;
            while(i>=0&&buf[i]!='\n')i--;
            if(i<0)throw new IOException();
            if(i!=buf.length-1)f.setLength(from+i+1);
            int end=i;
            while(--i>=0&&buf[i]!='\n'){}
            String[] row=new String(buf,i+1,end-i-1,StandardCharsets.UTF_8).split(";",-1);
            if(row.length<8||row[3].equals("Sequenz"))return 0;
            return Long.parseLong(row[3]);
        }
    }
    private long lastRow;
    private static String name(String[] list,int n){return n<list.length?list[n]:"Code "+n;}
    private static String radio(ByteBuffer b,boolean rx){
        String[] commands={"–","Heizen","Stopp","Status","Messwerte","Anpassen","Info","Startmeldung","Update","BT ein","BT aus","Betriebsstunden","Fehlerspeicher","Aufnahme ein","Aufnahme aus"};
        String[] phases={"–","Anfrage","Rückfrage","Bestätigung","Ergebnis"};
        String[] outcomes={"Ausstehend","Angenommen","Gestoppt","Beschäftigt","Fehler","Inaktiv","Aktiv","Unklar","Nachlauf"};
        int cmd=b.get(34)&255,phase=b.get(35)&255;
        boolean measurement=b.get(40)!=0&&b.getShort(55)!=0;
        return String.join(";",rx?"XIAO > T114":"T114 > XIAO",name(commands,cmd),name(phases,phase),
            phase==4?name(outcomes,b.get(36)&255):"",Long.toString(u32(b,45)),
            rx?Short.toString(b.getShort(49)):"",rx?Float.toString(b.getShort(51)/4f):"",
            cmd==1||cmd==5?Integer.toString(b.get(37)&255):"",cmd==1||cmd==5?Integer.toString(b.get(38)&255):"",
            phase==4?Long.toString(u32(b,41)):"",measurement?Integer.toString((b.get(53)&255)-50):"",
            measurement?Integer.toString(b.getShort(55)&65535):"",measurement?Integer.toString(b.get(54)&255):"",
            b.get(40)!=0&&!measurement?Integer.toString(b.get(54)&255):"");
    }
    private void save(ByteBuffer b,int kind,byte[] packet)throws IOException{
        int id=b.getInt(13);
        long stamp=u32(b,17),delta=u32(b,21),wall=b.getLong(25);
        delta+=(wall>>>48)<<32;
        wall&=0x0000ffffffffffffL;
        // A self-resumed T114 has no trustworthy UTC clock. Preserve relative timing only.
        boolean relative=wall==1;
        if(id==0||(!relative&&(wall<1577836800000L||wall>=4102444800000L)))throw new IOException();
        String origin=relative?"ohne_Uhrzeit":FILE.format(Instant.ofEpochMilli(wall).atZone(zone));
        String name=String.format(Locale.ROOT,"WBus_%s_%08x.csv",origin,id);
        if(!current.equals(name)){
            closeFile();
            if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
            File target=new File(dir,name);
            lastRow=tail(target);
            file=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(target,true),StandardCharsets.UTF_8));
            if(target.length()==0)file.write("Zeit;Seit_Start_ms;T114_ms;Sequenz;Typ;Bytes;Hex;Fehlende_Bloecke;Richtung;Befehl;Phase;Ergebnis;Vorgang;RSSI_dBm;SNR_dB;Soll_C;Dauer_min;Rest_s;Ist_C;Spannung_mV;Flamme;Messfehler;Busphase;Byte_ab_1;Erwartet_Hex;Empfangen_Hex\n");
            current=name;view.filename=name;
        }
        if(lastRow>=cursor)return;
        StringBuilder hex=new StringBuilder();
        boolean mesh=kind==5||kind==6;
        boolean mismatch=kind==7;
        String detail=";;;;";
        if(mismatch){
            if(packet.length!=37)throw new IOException();
            String[] stages={"–","Busruhe","WAKE-Echo","INIT","PROBE","ACK"};
            detail=String.format(Locale.ROOT,";%s;%d;%02X;%02X",name(stages,packet[33]&255),
                (packet[34]&255)+1,packet[35]&255,packet[36]&255);
        }
        if(mesh&&packet.length!=57)throw new IOException();
        for(int i=33;!mesh&&!mismatch&&i<packet.length;i++){
            int v=packet[i]&255;
            if(i>33)hex.append(' ');
            hex.append(HEX.charAt(v>>4)).append(HEX.charAt(v&15));
        }
        String type=mismatch?"W-Bus 0x89":kind==1?"START":kind==2?"STOP":kind==3?"RX":kind==4?"TX":kind==5?"LoRa RX":"LoRa TX";
        file.write((relative?"":TIME.format(Instant.ofEpochMilli(wall+delta).atZone(zone)))+";"+delta+";"+stamp+";"+
            cursor+";"+type+";"+(mesh||mismatch?"":Integer.toString(packet.length-33))+";"+hex+";"+gap+";"+
            (mesh?radio(b,kind==5):";;;;;;;;;;;;;")+detail+"\n");
        gap=0;lastRow=cursor;if(!mesh&&!mismatch)bytes+=packet.length-33;
        if(kind==2)closeFile();
    }
    void accept(byte[] packet,long now){
        if(!waiting||!matches(packet))return;
        ByteBuffer b=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        if(b.getInt(4)!=token)return;
        int kind=packet[12]&255;
        try{
            if(kind==0){
                if(count!=-1||packet.length!=27)return;
                long offered=u32(b,21),end=u32(b,8),oldest=u32(b,13);
                int n=packet[25]&255;
                if(oldest==0||oldest>offered||offered+n>end||n>12)return;
                total=end;active=b.getInt(17);flashError=packet[26]!=0;
                boolean declined=operation==2&&active==0||operation==3&&active!=0;
                if(!connected||operation!=1||!view.transition){
                    view.recording=view.desired=active!=0;view.transition=false;
                }
                connected=true;
                if(!failed){
                    if(offered>cursor){gap+=offered-Math.max(cursor,1);missing+=offered-Math.max(cursor,1);}
                    else if(offered<cursor){gap++;missing++;}
                    cursor=offered;
                }
                count=n;
                state();
                if(declined&&!flashError)view.message=active==0?"Aufnahme nicht gestartet":"Stopp fehlgeschlagen · Aufnahme läuft";
            }else{
                if(failed||count<=0||kind>7||packet.length<33||u32(b,8)!=cursor)return;
                save(b,kind,packet);
                ++cursor;--count;
            }
            if(count==0||failed){
                if(!failed&&kind!=0)checkpoint();
                waiting=false;
                due=failed?now+5000:cursor<total?now:active!=0?now+350:now+10000;
                if(active==0&&cursor>=total)closeFile();
                state();
            }
        }catch(IOException|RuntimeException e){
            failed=true;waiting=false;due=now+5000;
            try{closeFile();}catch(IOException ignored){}
            state();
        }
    }
    void close(){
        try{
            if(file!=null&&!failed)checkpoint();
        }catch(IOException e){failed=true;}
        try{closeFile();}catch(IOException e){failed=true;}
        view.recording=view.transition=view.desired=false;
        view.message=failed?"CSV-Schreibfehler · erneut verbinden":
            active!=0?(persistent?"Aufnahme läuft bis zum manuellen Ausschalten":"T114 zeichnet bis zum Fensterende weiter"):"Ringspeicher getrennt";
    }
}
