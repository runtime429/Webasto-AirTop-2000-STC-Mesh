package de.vito.fernwaerme;

import java.io.*;
import java.security.*;
import java.nio.file.*;

final class SerialTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static final class Mock implements SerialDfu.Port {
        final MessageDigest hash;
        int count,part,progress;
        boolean reject;
        Mock()throws Exception{hash=MessageDigest.getInstance("SHA-256");}
        public void write(byte[] packet){
            check(part==0);
            hash.update(packet);
            count++;
        }
        public int read(byte[] b){
            int ack=((count+1)&7)<<3;
            if(reject&&count==2)ack=8;
            if(part==0){part=1;b[0]=(byte)192;b[1]=(byte)ack;return 2;}
            part=0;b[0]=0;b[1]=0;b[2]=(byte)-ack;b[3]=(byte)192;return 4;
        }
        public void pause(int millis){check(millis>0);}
        public void status(String s,int percent){check(percent>=progress);progress=percent;}
        String digest(){
            StringBuilder s=new StringBuilder();
            for(byte b:hash.digest())s.append(String.format("%02x",b&255));
            return s.toString();
        }
    }
    public static void main(String[] args)throws Exception{
        check(SerialDfu.model(0x239a,0x71,"HT-n5262")==2);
        check(SerialDfu.model(0x2886,0x45,"XIAO nRF52840 Sense")==1);
        check(SerialDfu.model(0x239a,0x71,"XIAO nRF52840 Sense")==0);
        check(SerialDfu.model(0x239a,0x4405,"HT-n5262")==0);
        String tag="r10-android-v0.18",link=ApkAsset.PREFIX+tag+"/w447.ota";
        check(ReleaseDownload.firmwareRevision(false,false,tag,"uploaded","w447.ota",link,1300000)==10);
        check(ReleaseDownload.firmwareRevision(true,false,tag,"uploaded","w447.ota",link,1300000)<0);
        check(ReleaseDownload.firmwareRevision(false,true,tag,"uploaded","w447.ota",link,1300000)<0);
        check(ReleaseDownload.firmwareRevision(false,false,tag,"uploaded","w447.ota",link+"?",1300000)<0);
        check(ReleaseDownload.firmwareRevision(false,false,tag,"uploaded","w447.ota",link,9999999)<0);
        if(args.length==0)return;
        UpdateBundle u=new UpdateBundle(Files.readAllBytes(Paths.get(args[0])),Files.readAllBytes(Paths.get(args[1])),10);
        for(boolean t:new boolean[]{true,false}){
            Mock ok=new Mock();
            new SerialDfu(u,t).install(ok);
            check(ok.count>1000&&ok.progress==99);
            // Reference streams generated from the same signed files by adafruit-nrfutil.
            String digest=ok.digest();
            System.out.println((t?"T114":"XIAO")+" USB packets "+ok.count+" SHA256 "+digest);
            if(args.length==4)check(digest.equals(args[t?2:3]));
            Mock bad=new Mock();bad.reject=true;
            try{new SerialDfu(u,t).install(bad);throw new AssertionError();}
            catch(IOException expected){check(bad.count==2);}
        }
        System.out.println("PASS USB model, release origin, signed images, partial ACK, sequence wrap, rejected ACK");
    }
}
