package de.vito.fernwaerme;

import java.util.Arrays;
import static de.vito.fernwaerme.Wire.*;

final class DirectTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static byte[] report(Job j,byte...data){
        byte[] b=Arrays.copyOf(j.frame(),32+data.length);
        b[2]=4;b[20]=5;System.arraycopy(data,0,b,32,data.length);return b;
    }
    static void telemetry(){
        RadioContact contact=new RadioContact();
        check(!contact.recent(0)&&contact.summary(0).contains("warte"));
        contact.timeout();check(!contact.recent(1)&&contact.summary(1).contains("nicht"));
        contact.answered(20);
        check(contact.recent(20)&&contact.recent(90019)&&!contact.recent(90020));
        contact.answered(90500);contact.timeout();
        check(!contact.recent(91000)&&contact.summary(91000).contains("unbestätigt"));
        contact.answered(93000);check(contact.recent(93001));
        contact.reset();check(!contact.recent(93002));
        History history=new History();
        for(boolean radio:new boolean[]{false,true})for(boolean withVersion:new boolean[]{false,true}){
            Job job=new Job(SAMPLE,24,40,0,withVersion);
            int size=withVersion?56:32;
            byte[] data=Arrays.copyOf(radio?job.radioFrame(0):job.frame(),size+(radio?3:2));
            check(data[14]=='P'&&data[15]=='1'&&data[16]=='6');
            data[2]=4;data[20]=6;data[28]=70;data[29]=1;data[30]=0x22;data[31]=0x38;
            if(radio)data[size]=2;
            if(withVersion){
                byte[] ver="R16-2.7.26".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                System.arraycopy(ver,0,data,32,ver.length);
            }
            data[data.length-2]=(byte)0xd0;data[data.length-1]=7;
            check(job.receive(Arrays.copyOf(data,data.length+1),1)==null);
            Result r=job.receive(data,10);
            check(r!=null&&r.watts==2000&&r.mv==14370&&r.temp==20&&r.flame==1);
            check(r.recorderState==(radio?2:-1)&&(!withVersion||r.firmware.equals("R16-2.7.26")));
            history.accept(r,false,10,10);check(history.last().value(2)==2000);
        }
        Job old=new Job(SAMPLE,24,40,0);
        byte[] plain=Arrays.copyOf(old.frame(),32);plain[2]=4;plain[20]=6;plain[28]=70;plain[30]=0x22;plain[31]=0x38;
        Result legacy=old.receive(plain,10);
        check(legacy.watts==-1);history.accept(legacy,false,20,20);
        check(Float.isNaN(history.last().value(2)));
        Job fresh=new Job(SAMPLE,24,40,0);
        byte[] zero=Arrays.copyOf(fresh.frame(),34);
        System.arraycopy(plain,20,zero,20,12);zero[2]=4;
        check(fresh.receive(zero,1).watts==0);
        java.nio.ByteBuffer b=java.nio.ByteBuffer.allocate(57).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put(33,(byte)4);b.put(35,(byte)2);b.put(36,(byte)19);
        check(ArchiveEntry.type(b,true).equals("BT Ereignis")&&ArchiveEntry.fields(b,true).contains("Getrennt;;HCI 0x13"));
        check(ArchiveEntry.fields(b,true).split(";",-1).length==14);
        b.put(34,(byte)SAMPLE);b.put(35,(byte)4);b.put(36,(byte)6);b.put(40,(byte)2);
        b.putShort(49,(short)2000);b.putShort(55,(short)14370);
        check(ArchiveEntry.fields(b,false).contains("T114 > Handy;Messwerte;Ergebnis;Aktiv"));
        check(ArchiveEntry.power(b,false).equals("2000")&&ArchiveEntry.type(b,false).equals("BT TX"));
        b.put(33,(byte)2);
        check(ArchiveEntry.type(b,false).equals("LoRa TX")&&ArchiveEntry.power(b,false).equals("2000"));
        System.out.println("PASS LoRa freshness and timeout, old and new power readings, BLE events and CSV");
    }
    public static void main(String[] args)throws Exception{
        telemetry();
        Job on=new Job(BT_ON,24,40,0);
        byte[] challenge=on.frame();challenge[2]=2;challenge[8]=33;
        check(on.receive(challenge,500)==null&&on.phase==2);
        check(!on.confirm(2400)&&on.confirm(2500));
        byte[] answer=Arrays.copyOf(on.frame(),40);
        answer[2]=4;answer[20]=1;Arrays.fill(answer,28,34,(byte)'6');answer[34]=1;
        byte[] wrong=answer.clone();wrong[8]++;
        check(on.receive(wrong,4000)==null);
        Result ticket=on.receive(answer,4000);
        check(ticket.proof[0]==33&&on.receive(answer,4500)==null);
        ReceiverAccess access=new ReceiverAccess();
        long end=ReceiverAccess.WINDOW+5000;
        access.remember(ticket,end);
        check(!ReceiverAccess.resume(false,end,5001)&&ReceiverAccess.resume(true,end,5001));
        check(!ReceiverAccess.resume(true,end,end)&&!ReceiverAccess.resume(true,end,4999));
        Result first=access.get(5010);
        check(first!=ticket&&first.proof!=ticket.proof&&first.pin.equals("666666"));
        Arrays.fill(first.proof,(byte)0);
        Result again=access.get(5020);
        check(again.proof[0]==33&&again.address.equals(ticket.address));
        again.pin=null;
        access.remember(again,end);
        check(access.get(5030).pin==null&&access.get(end-1).proof[0]==33);
        check(access.get(end)==null&&access.expires()==0);
        access.remember(ticket,end);access.clear();check(access.get(5000)==null);
        ReceiverAccess.Renewal renewal=new ReceiverAccess.Renewal();
        Job close=new Job(BT_OFF,24,40,0);
        check(!renewal.answered(close,1,1000)&&renewal.next(3000)==null);
        renewal.arm(close);
        check(renewal.next(5000)==null);
        check(!renewal.answered(close,3,5000)&&renewal.next(8000)==null);
        renewal.arm(close);
        check(!renewal.answered(new Job(BT_OFF,24,40,0),1,1000)&&renewal.next(9000)==null);
        renewal.arm(close);check(renewal.answered(close,1,4000));
        check(renewal.next(5799)==null&&renewal.next(5800).command==BT_ON&&renewal.next(9000)==null);
        renewal.arm(close);renewal.answered(close,1,2000);renewal.reset();
        check(renewal.next(9999)==null);
        renewal.arm(close);renewal.reset();check(!renewal.answered(close,1,3000));
        System.out.println("PASS independent transport choice, PIN lifetime, grant reuse, expiry and confirmed pairing renewal");
        Job off=new Job(BT_OFF,24,40,0);
        challenge=off.frame();challenge[2]=2;challenge[8]=1;
        check(off.receive(challenge,20)==null&&off.confirm(2050));
        answer=off.frame();answer[2]=4;answer[20]=1;
        check(off.receive(answer,3000).code==1);
        Job h=new Job(HOURS,24,40,0);
        byte[] b=report(h,new byte[]{1,0,9,2,1,55,0,12});
        byte[] bad=b.clone();bad[37]=60;check(h.receive(bad,1000)==null);
        String s=Diagnostics.describe(HOURS,h.receive(b,20000));
        check(s.contains("513 h 55")&&s.contains("256 h 09")&&s.contains("12"));
        Job f=new Job(ERRORS,24,40,0);
        b=report(f,new byte[]{2,(byte)0x84,0,(byte)0xfe,3});
        bad=b.clone();bad[32]=3;check(f.receive(bad,1000)==null);
        s=Diagnostics.describe(ERRORS,f.receive(b,2000));
        check(s.contains("0x84")&&s.contains("niedrig")&&s.contains("0xFE")&&s.contains("nicht zugeordnet"));
        Job e=new Job(ERRORS,24,40,0);
        check(Diagnostics.describe(ERRORS,e.receive(report(e,(byte)0),1000)).contains("leeren"));
        Job missed=new Job(ERRORS,24,40,0);
        b=report(missed);b[29]=(byte)0x8b;
        check(Diagnostics.describe(ERRORS,missed.receive(b,1000)).contains("Keine gültige"));
        check(ApkVersion.asset("AirTop-Mesh-0.17.apk")>ApkVersion.installed("0.16-r10"));
        check(ApkVersion.asset("AirTop-Mesh-0.16.apk")==ApkVersion.installed("0.16-r10"));
        check(ApkVersion.asset("AirTop-Mesh-0.16.1.apk")>ApkVersion.installed("0.16-r10"));
        check(ApkVersion.asset("other-0.20.apk")==-1&&ApkVersion.asset("AirTop-Mesh-0.18-debug.apk")==-1);
        String apk="AirTop-Mesh-0.18.apk",tag="android-v0.18",link=ApkAsset.PREFIX+tag+"/"+apk;
        String digest="sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        ApkAsset next=ApkAsset.choose(null,false,false,tag,"uploaded",apk,link,digest,3);
        check(next!=null&&next.newer("0.17")&&!next.newer("0.18")&&!next.newer("0.19")&&!next.newer("?"));
        check(ApkAsset.choose(null,true,false,tag,"uploaded",apk,link,digest,3)==null);
        check(ApkAsset.choose(null,false,true,tag,"uploaded",apk,link,digest,3)==null);
        check(ApkAsset.choose(null,false,false,tag,"uploaded",apk,link.replace("github.com","example.org"),digest,3)==null);
        check(ApkAsset.choose(null,false,false,tag,"uploaded",apk,link,"",3)==null);
        check(ApkAsset.choose(null,false,false,tag,"uploaded",apk,link,digest,20000000)==null);
        check(ApkAsset.choose(next,false,false,tag,"uploaded",apk.replace("18","16"),link.replace("0.18.apk","0.16.apk"),digest,3)==next);
        next.check(new byte[]{97,98,99});
        try{next.check(new byte[]{97,98,100});throw new AssertionError();}catch(java.io.IOException expected){}
        try{next.check(new byte[]{97,98});throw new AssertionError();}catch(java.io.IOException expected){}
        System.out.println("PASS direct tickets, close, hours, faults, timeouts, APK versions, release selection, origin and SHA-256");
    }
}
