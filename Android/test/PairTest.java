package de.vito.fernwaerme;
import java.net.URL;
import java.util.Arrays;

final class PairTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    static void reject(Runnable fn){
        try{fn.run();throw new AssertionError("Unexpected acceptance");}
        catch(IllegalArgumentException expected){}
    }
    static byte[] read(int role,int id){
        byte[] b=new byte[80];b[1]=87;b[2]=52;b[3]=7;b[4]=(byte)role;b[5]=9;
        b[8]=(byte)id;b[12]=(byte)(id+5);
        return b;
    }
    public static void main(String[] args)throws Exception{
        byte[] a=read(1,1),b=read(2,2);
        NodePair x=new NodePair(a,1,7),t=new NodePair(b,2,7);
        check(!x.bound(t)&&!t.bound(x));
        byte[] written=t.request(x);check(written[3]==8&&written[4]==2&&written[44]==1);
        written[6]=1;
        NodePair t2=new NodePair(written,2,8);
        check(t2.same(t)&&t2.bound(x));
        byte[] saved=x.request(t2);saved[6]=1;
        NodePair x2=new NodePair(saved,1,8);
        check(x2.bound(t2)&&t2.bound(x2));
        check(!x2.same(new NodePair(read(1,8),1,7)));
        reject(()->x2.request(new NodePair(read(2,4),2,7)));
        reject(()->new NodePair(b,1,7));
        reject(()->new NodePair(a,1,8));
        reject(()->new NodePair(Arrays.copyOf(a,79),1,7));
        reject(()->x.request(x));
        reject(()->x.request(new NodePair(read(2,1),2,7)));
        for(int i:new int[]{0,1,2,3,4,5,6,7,8,12,44,48}){
            byte[] v=a.clone();v[i]=(byte)(i==8||i==12?0:77);
            reject(()->new NodePair(v,1,7));
        }
        byte[] route=new byte[104];route[1]=87;route[2]=52;route[3]=1;
        route[64]=1;route[68]=2;route[72]=7;
        new Wire.Route(route,1);
        reject(()->new Wire.Route(route,2));
        reject(()->new Wire.Route(Arrays.copyOf(route,64),1));
        route[72]=0;reject(()->new Wire.Route(route,1));
        check(ReleaseDownload.allowed(new URL(ReleaseDownload.SOURCE)));
        check(ReleaseDownload.allowed(new URL("https://release-assets.githubusercontent.com/download")));
        for(String url:new String[]{"http://github.com/download","https://github.com.example.org/download",
                "https://example.org@github.com","https://github.com:8080/"})
            check(!ReleaseDownload.allowed(new URL(url)));
        System.out.println("PASS USB pair steps, conflicts, malformed frames, radio route and download origin");
    }
}
