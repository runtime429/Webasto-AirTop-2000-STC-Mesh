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
    public static void main(String[] args)throws Exception {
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
        check(UpdateBundle.revision("SIM-R11-2.7.26")==-1);
        check(UpdateBundle.revision("R11-2.7.26.54e0d8d")==11);
        System.out.println("OK radio challenge, malformed messages, late result, replay, model filter");
        if(args.length==0)return;
        byte[] f=Files.readAllBytes(Paths.get(args[0])),k=Files.readAllBytes(Paths.get(args[1]));
        UpdateBundle u=new UpdateBundle(f,k,11);
        check(u.revision==11);
        for(int p:new int[]{0,9,16,30,f.length/2,f.length-1}){
            byte[] tampered=f.clone();tampered[p]^=1;bad(tampered,k,11);
        }
        bad(f,k,12);bad(Arrays.copyOf(f,f.length-1),k,11);
        check(Arrays.equals(u.image(true),Files.readAllBytes(Paths.get(args[2]))));
        check(Arrays.equals(u.image(false),Files.readAllBytes(Paths.get(args[3]))));
        System.out.println("OK signature, target selection, truncation, changed data, rollback protection");
    }
}
