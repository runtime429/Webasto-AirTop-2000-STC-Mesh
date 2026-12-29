package de.vito.fernwaerme;
import java.nio.*;
import java.util.*;
import java.nio.file.*;
final class UpdateTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void bad(byte[] f,byte[] k,int floor)throws Exception {
        try{new UpdateBundle(f,k,floor);throw new AssertionError();}
        catch(java.io.IOException|java.security.GeneralSecurityException ok){}
    }
    private static void apkCache()throws Exception {
        byte[] raw="abc".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        String tag="r15-android-v0.23",name="AirTop-Mesh-0.23.apk";
        ApkAsset asset=ApkAsset.choose(null,false,false,tag,"uploaded",name,ApkAsset.PREFIX+tag+"/"+name,
            "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",raw.length);
        check(asset!=null&&asset.newer("0.21")&&asset.newer("0.22")&&!asset.newer("0.23"));
        Path cache=Files.createTempFile("airtop-test-", ".apk");
        try{
            int[] requests={0};
            ApkAsset.Fetcher network=(url,limit)->{
                check(asset.url.equals(url)&&limit==raw.length);requests[0]++;return raw;
            };
            check(Arrays.equals(raw,asset.obtain(cache.toFile(),network))&&requests[0]==1);
            Files.write(cache,raw);
            check(Arrays.equals(raw,asset.obtain(cache.toFile(),network))&&requests[0]==1);
            Files.write(cache,new byte[]{1,2,3});
            check(Arrays.equals(raw,asset.obtain(cache.toFile(),network))&&requests[0]==2);
            try{asset.obtain(cache.toFile(),(url,limit)->new byte[]{3,2,1});throw new AssertionError();}
            catch(java.io.IOException expected){}
            Files.delete(cache);
            check(Arrays.equals(raw,asset.obtain(cache.toFile(),network))&&requests[0]==3);
        }finally{Files.deleteIfExists(cache);}
        System.out.println("PASS APK download, verified cache, corrupt entry, invalid download and eviction");
    }
    public static void main(String[] args)throws Exception {
        apkCache();
        String mac="11:22:33:44:55:AA";
        check(DfuChecklist.matches(mac,mac.toLowerCase(),true,10,11,"T114_DFU",true,false));
        check(!DfuChecklist.matches(mac,"11:22:33:44:55:AB",true,10,11,"T114_DFU",true,false));
        check(!DfuChecklist.matches(mac,mac,false,10,11,"T114_DFU",true,false));
        check(!DfuChecklist.matches(mac,mac,true,10,9,"T114_DFU",true,false));
        check(!DfuChecklist.matches(mac,mac,true,10,11,"W447-T114",true,false));
        check(!DfuChecklist.matches(mac,mac,true,10,11,"XIAO_DFU",true,false));
        check(!DfuChecklist.matches(mac,mac,true,10,11,"T114_DFU",false,false));
        check(!DfuChecklist.matches(mac,mac,true,10,11,"T114_DFU",true,true));
        check(DfuChecklist.retry(true,4102,0,-1,false));
        check(!DfuChecklist.retry(true,4102,0,-1,true)&&!DfuChecklist.retry(false,4102,0,-1,false));
        check(!DfuChecklist.retry(true,4102,0,0,false)&&!DfuChecklist.retry(true,4102,0,10,false));
        check(!DfuChecklist.retry(true,4102,3,-1,false)&&!DfuChecklist.retry(true,2104,0,-1,false));
        DfuChecklist list=new DfuChecklist();
        String blank=list.display();
        check(blank.contains("T114_DFU offen")&&blank.contains("Daten (1532) · offen"));
        list.application(true,true);
        list.scanning(false);list.result(true,false);list.discovery(true,false,false,false,false);
        check(list.display().contains("Dienste-Cache")&&list.display().contains("T114_DFU gefunden"));
        list.scanning(true);list.result(true,false);list.discovery(false,true,true,false,true);
        check(list.display().contains("(2902) · fehlt")&&!list.display().contains("Dienste-Cache"));
        list.discovery(false,true,true,true,true);
        check(list.display().contains("2. Suche")&&!list.display().contains("fehlt"));
        list.reset();check(blank.equals(list.display()));
        System.out.println("PASS bonded T114 advertisement, stale services, CCCD, one 4102 retry before transfer only");
        String early=DfuStatus.describe(true,15,"Dienste prüfen",-1,4102,0,"SERVICE NOT FOUND");
        check(early.contains("T114 · R15")&&early.contains("Dienste prüfen")&&early.contains("4102")
            &&early.contains("SERVICE NOT FOUND")&&early.contains("Noch keine Prozentmeldung")&&!early.contains("0 %"));
        check(DfuStatus.serviceError(4101)&&DfuStatus.serviceError(4102)&&!DfuStatus.serviceError(133)
            &&!DfuStatus.serviceError(4096)&&!DfuStatus.serviceError(0));
        check(DfuStatus.describe(false,15,"DFU",0,133,2,null).contains("Zuletzt 0 %"));
        String late=DfuStatus.describe(false,15,"Übertragung",74,3,3,"REMOTE ERROR");
        check(late.contains("XIAO")&&late.contains("74 %")&&late.contains("Bootloader (Typ 3)"));
        Wire.Job j=new Wire.Job(Wire.UPDATE,24,40,0);
        byte[] response=j.frame();
        check(response.length==28&&response[3]==8&&response[2]==1);
        response[2]=2;response[8]=42;
        check(j.receive(response,1000)==null&&j.phase==2);
        check(!j.confirm(2999)&&j.confirm(3000));
        byte[] r=Arrays.copyOf(j.frame(),40);r[2]=4;r[20]=1;
        System.arraycopy("481521".getBytes("US-ASCII"),0,r,28,6);
        for(int i=0;i<6;i++)r[34+i]=(byte)(i+1);
        for(int at:new int[]{0,1,2,3,4,8,19,20,22,23,24,28}){
            byte[] wrong=r.clone();wrong[at]^=64;check(j.receive(wrong,21000)==null);
        }
        check(j.receive(Arrays.copyOf(r,28),22222)==null);
        Wire.Result result=j.receive(r,22800);
        check(result!=null&&"481521".equals(result.pin)&&"06:05:04:03:02:01".equals(result.address));
        check(j.receive(r,23000)==null);
        check(UpdateBundle.revision("SIM-R12-2.7.26")==-1);
        check(UpdateBundle.revision("R12-2.7.26.54e0d8d")==12);
        System.out.println("OK radio challenge, malformed messages, late result, replay, model filter");
        if(args.length==0)return;
        byte[] f=Files.readAllBytes(Paths.get(args[0])),k=Files.readAllBytes(Paths.get(args[1]));
        UpdateBundle u=new UpdateBundle(f,k,16);
        check(u.revision==16);
        for(int p:new int[]{0,9,16,30,f.length/2,f.length-1}){
            byte[] tampered=f.clone();tampered[p]^=1;bad(tampered,k,16);
        }
        bad(f,k,17);bad(Arrays.copyOf(f,f.length-1),k,16);
        check(Arrays.equals(u.image(true),Files.readAllBytes(Paths.get(args[2]))));
        check(Arrays.equals(u.image(false),Files.readAllBytes(Paths.get(args[3]))));
        System.out.println("OK signature, target selection, truncation, changed data, rollback protection");
    }
}
