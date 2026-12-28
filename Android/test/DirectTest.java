package de.vito.fernwaerme;

import java.util.Arrays;
import static de.vito.fernwaerme.Wire.*;

final class DirectTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static byte[] report(Job j,byte...data){
        byte[] b=Arrays.copyOf(j.frame(),32+data.length);
        b[2]=4;b[20]=5;System.arraycopy(data,0,b,32,data.length);return b;
    }
    public static void main(String[] args)throws Exception{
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
