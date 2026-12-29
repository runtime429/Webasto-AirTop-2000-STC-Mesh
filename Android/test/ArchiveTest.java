package de.vito.fernwaerme;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static de.vito.fernwaerme.Wire.*;

public final class ArchiveTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static ByteBuffer packet(byte[] req,int n,int seq,int kind){
        return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).put(req,0,8).putInt(seq).put((byte)kind);
    }
    static byte[] status(byte[] req,int next,int active,int first,int count){
        return packet(req,27,next,0).putInt(1).putInt(active).putInt(first).put((byte)count).put((byte)0).array();
    }
    static byte[] block(byte[] req,int number,int kind,int... payload){
        ByteBuffer b=packet(req,33+payload.length,number,kind).putInt(55).putInt(number*100).putInt(number*100-100).putLong(1797711111000L);
        for(int p:payload)b.put((byte)p);
        return b.array();
    }
    static int from(byte[] request){return ByteBuffer.wrap(request).order(ByteOrder.LITTLE_ENDIAN).getInt(9);}
    static void checkRows(File dir)throws Exception{
        File[] files=dir.listFiles(f->f.getName().endsWith(".csv"));
        check(files!=null&&files.length==1);
        List<String> rows=Files.readAllLines(files[0].toPath());
        check(rows.size()==8&&WBusArchive.csvName(files[0].getName()));
        for(String row:rows)check(row.split(";",-1).length==27);
        check(rows.get(1).contains(";START;")&&rows.get(2).contains(";RX;3;00 FF 01;"));
        check(rows.get(3).contains(";LoRa RX;")&&rows.get(3).contains(";XIAO > T114;Heizen;Anfrage;;0;-100;2.0;24;40;"));
        check(rows.get(4).contains(";TX;3;00 FF 01;")&&rows.get(5).contains(";LoRa TX;"));
        check(rows.get(6).contains(";W-Bus 0x89;")&&rows.get(6).endsWith(";INIT;7;2A;2B;"));
        check(rows.get(7).contains(";STOP;"));
    }
    static void feed(WBusArchive a,byte[] req,DataInputStream src,int n)throws Exception{
        for(int i=0;i<n;i++){
            int length=src.readUnsignedByte();
            byte[] data=new byte[length];src.readFully(data);System.arraycopy(req,4,data,4,4);
            a.accept(data,100+i);
        }
    }
    public static void main(String[] args)throws Exception{
        long wall=1797711111234L;
        for(int op:new int[]{RECORD_ON,RECORD_OFF}){
            Job job=new Job(op,24,40,0);
            byte[] challenge=job.radioFrame(wall);
            check(challenge[3]==op&&challenge[2]==1&&challenge.length==28);
            challenge[2]=2;challenge[8]=42;
            check(job.receive(challenge,100)==null&&job.confirm(2100));
            byte[] reply=job.radioFrame(wall);
            ByteBuffer data=ByteBuffer.wrap(reply).order(ByteOrder.LITTLE_ENDIAN);
            check(data.getInt(24)==(op==RECORD_ON?wall/1000:0)&&reply[2]==3);
            reply[2]=4;data.putInt(24,0);reply[20]=(byte)(op==RECORD_ON?2:1);
            check(job.receive(reply,2300)==null);
            reply[20]=(byte)(op==RECORD_ON?1:2);
            reply[8]^=1;check(job.receive(reply,2301)==null);reply[8]^=1;
            check(job.receive(reply,2302).code==reply[20]&&job.receive(reply,2303)==null);
        }
        for(int op:new int[]{STATUS,INFO,SAMPLE}){
            for(int state=-1;state<=3;state++){
                Job job=new Job(op,24,40,0);
                int length=op==INFO?56:32;
                byte[] p=Arrays.copyOf(job.radioFrame(wall),length+(state<0?0:1));
                check(p[11]=='R'&&p[12]=='1'&&p[13]=='3');
                p[2]=4;p[20]=5;
                if(op==INFO)System.arraycopy("R13-test".getBytes("US-ASCII"),0,p,32,8);
                if(state>=0){
                    p[length]=4;check(job.receive(p,1)==null);
                    p[length]=(byte)state;
                }
                Result result=job.receive(p,2);
                check(result!=null&&result.recorderState==state&&!result.active());
                if(op==INFO)check("R13-test".equals(result.firmware));
            }
        }
        System.out.println("PASS LoRa recording start, stop, confirmation, replay, state and legacy reads");
        Monitoring m=new Monitoring();
        Result idle=new Result(5,24,40,0,0);
        check(!m.resumeSample(STATUS,idle));
        m.radioTimeout(SAMPLE);m.radioTimeout(SAMPLE);m.radioTimeout(STATUS);
        check(!m.resumeSample(START,idle)&&m.resumeSample(STATUS,idle)&&!m.resumeSample(STATUS,idle));
        m.radioTimeout(STATUS);check(m.resumeSample(INFO,idle));
        m.radioTimeout(SAMPLE);check(!m.resumeSample(SAMPLE,idle)&&!m.resumeSample(STATUS,idle));
        check(Monitoring.readFailure(0x89).contains("W-Bus"));
        File dir=Files.createTempDirectory(Paths.get(args[0]),"ring").toFile();
        WBusCapture view=new WBusCapture();
        WBusArchive a=new WBusArchive(dir,"AA:BB",view);
        wall=1797711111000L;
        byte[] req=a.tick(1,wall);
        check(req[8]==1&&from(req)==0);
        int[] mesh=new int[24];
        mesh[0]=2;mesh[1]=mesh[2]=1;mesh[4]=24;mesh[5]=40;mesh[16]=156;mesh[17]=255;mesh[18]=8;
        DataInputStream src=args.length>1?new DataInputStream(new FileInputStream(args[1])):null;
        if(src!=null)feed(a,req,src,6);
        else{
            a.accept(status(req,6,55,1,5),10);
            a.accept(block(req,1,1),20);a.accept(block(req,2,3,0,255,1),30);
            a.accept(block(req,3,5,mesh),40);a.accept(block(req,4,4,0,255,1),50);
            a.accept(block(req,5,6,mesh),60);
        }
        check(view.recording);a.close();
        a=new WBusArchive(dir,"AA:BB",view);
        req=a.tick(1,wall);check(from(req)==6&&req[8]==1);
        if(src!=null){feed(a,req,src,3);src.close();}
        else{
            a.accept(status(req,8,0,6,2),10);
            a.accept(block(req,6,7,3,6,42,43),20);
            a.accept(block(req,7,2),30);
        }
        check(!view.recording&&!view.transition);a.close();checkRows(dir);
        a=new WBusArchive(dir,"AA:BB",view);req=a.tick(1,wall);check(from(req)==8);
        a.accept(status(req,8,0,8,0),2);check(a.tick(10000,wall)==null);
        view.request(true);req=a.tick(11000,wall);check(req[8]==2);
        a.accept(status(req,21,99,20,1),11010);
        check(view.recording&&view.message.contains("12 Blöcke fehlen"));
        view.request(false);req=a.tick(12000,wall);check(req[8]==3);
        a.accept(status(req,21,0,20,1),12001);
        check(!view.recording);a.close();
        File resumed=Files.createTempDirectory(Paths.get(args[0]),"resumed").toFile();
        a=new WBusArchive(resumed,"CC:DD",view,true);
        req=a.tick(1,wall);check(req[25]==13);a.accept(status(req,1,0,1,0),2);
        view.request(true);req=a.tick(3,wall);check(req[8]==2&&req[25]==13);
        a.accept(status(req,4,55,1,3),4);
        for(int i=1;i<=3;i++){
            byte[] data=block(req,i,3,42);
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(21,i==1?0:i==2?21600001:12)
               .putLong(25,i==3?(1L<<48)|1L:1L);
            a.accept(data,5+i);
        }
        check(view.recording);a.close();
        check(view.message.contains("manuellen"));
        List<String> rows=Files.readAllLines(new File(resumed,"WBus_ohne_Uhrzeit_00000037.csv").toPath());
        check(rows.size()==4&&rows.get(2).startsWith(";21600001;")&&rows.get(3).startsWith(";4294967308;"));
        File saved=new File(resumed,"WBus_ohne_Uhrzeit_00000037.csv");
        check(WBusArchive.csvName(saved.getName())&&!WBusArchive.csvName("../"+saved.getName()));
        byte[] baseline=Files.readAllBytes(saved.toPath());
        ByteArrayOutputStream copy=new ByteArrayOutputStream();
        try(RandomAccessFile open=new RandomAccessFile(saved,"rw")){
            open.seek(open.length());open.writeBytes("unvollstaendig;");
            WBusArchive.exportRows(open,copy);
        }
        check(Arrays.equals(baseline,copy.toByteArray()));
        System.out.println("PASS live export of complete CSV rows and file names");
        System.out.println("PASS persistent capture, elapsed beyond six hours, rollover and unknown UTC after reboot");
        System.out.println("PASS "+(src==null?"Java":"ARM to Android")+" mixed CSV, 0x89, resume, no duplicates, overwrite, start/stop and radio recovery");
    }
}
