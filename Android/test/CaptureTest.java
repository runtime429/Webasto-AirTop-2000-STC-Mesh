package de.vito.fernwaerme;

import java.nio.*;
import java.nio.file.*;
import java.util.*;

final class CaptureTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static byte[] record(byte[] request,int type,int seq,int ms,int... payload){
        ByteBuffer b=ByteBuffer.allocate(17+payload.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put(request,0,8).put((byte)type).putInt(seq).putInt(ms);
        for(int p:payload)b.put((byte)p);
        return b.array();
    }
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory(Paths.get(args[0]),"capture");
        long wall=1800000000000L;
        WBusCapture log=new WBusCapture();
        check(!log.busy()&&log.tick(dir.toFile(),1,wall)==null);
        log.request(true);
        byte[] start=log.tick(dir.toFile(),2,wall);
        check(start.length==28&&start[8]==1&&log.transition&&!log.recording);
        Path path=dir.resolve(log.filename);
        byte[] wrong=record(start,1,0,-80);wrong[5]^=15;
        log.accept(wrong,2,wall);check(!log.recording);
        log.accept(record(start,1,0,-80),3,wall);
        check(log.recording&&!log.transition);
        log.accept(record(start,4,1,-70,0x24,2,0x10,0x36),15,wall);
        log.accept(record(start,3,2,-50,0x24,2,0x10,0x36),30,wall);
        log.accept(record(start,3,4,60,0,255,1,52),200,wall);
        check(log.tick(dir.toFile(),5100,wall)[8]==5);
        log.accept(record(start,5,5,5100),5200,wall);
        log.request(false);
        check(log.tick(dir.toFile(),5220,wall)[8]==2);
        log.accept(record(start,2,6,5230),5240,wall);
        check(!log.busy()&&log.message.contains("1 fehlende"));
        List<String> lines=Files.readAllLines(path);
        check(lines.size()==6&&lines.get(1).contains(";START;")&&lines.get(2).contains(";TX;4;24 02 10 36;0"));
        check(lines.get(3).contains(";RX;4;24 02 10 36;0")&&lines.get(4).contains(";140;60;4;RX;4;00 FF 01 34;1"));
        check(lines.get(5).contains(";STOP;"));
        log.request(true);
        byte[] next=log.tick(dir.toFile(),6000,wall);
        Path path2=dir.resolve(log.filename);
        check(!path2.equals(path));
        log.accept(record(next,1,0,0),6010,wall);
        log.close("Direktverbindung beendet");
        check(!log.busy()&&Files.readString(path2).contains("ABBRUCH"));
        check(log.tick(dir.toFile(),7000,wall)==null);
        log.request(true);
        log.tick(dir.toFile(),7100,wall);
        check(log.tick(dir.toFile(),13500,wall)[8]==2&&!log.busy());
        log.request(true);
        check(log.tick(path.toFile(),14000,wall)==null&&!log.busy());
        System.out.println("PASS W-Bus capture: off by default, session ID, RX/TX, wrap, packet gap, heartbeat, stop, disconnect, timeout, storage failure");
    }
}
