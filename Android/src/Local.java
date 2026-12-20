package de.vito.fernwaerme;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Local {
    static final String NAME="w447-webasto";
    static final long GRACE=60000;
    static final int GET=1, ARM=2, REMOVE=3, CANCEL=4, KEEP=5, RELEASE=6;
    // At most one explicit request per connection. Never carry it to another link.
    static final class Commands {
        private Wire.Job pending;
        synchronized boolean offer(Wire.Job job){
            if(pending!=null&&job.command!=Wire.STOP)return false;
            pending=job;
            return true;
        }
        synchronized Wire.Job take(){
            Wire.Job next=pending;
            pending=null;
            return next;
        }
        synchronized void reset(){pending=null;}
    }
    static final class Recovery {
        volatile long until;
        volatile boolean restored;
        void good(){restored=true;until=0;}
        void lost(long now){if(restored && until==0)until=now+GRACE;}
        boolean retry(long now){return restored && now<until;}
        boolean expired(long now){return until!=0&&now>=until;}
        long backoff(long now){return Math.max(0,Math.min(1500L,until-now));}
    }
    static byte[] message(int cmd){return new byte[]{0,87,52,(byte)cmd};}
    static byte[] arm(String pin){
        if(!pin.matches("[1-9][0-9]{5}"))throw new IllegalArgumentException();
        byte[] b=Arrays.copyOf(message(ARM),10);
        System.arraycopy(pin.getBytes(StandardCharsets.US_ASCII),0,b,4,6);
        return b;
    }
    static String addr(byte[] d,int n){
        StringBuilder b=new StringBuilder();
        for(int i=5;i>=0;i--){if(i<5)b.append(':');b.append(String.format(Locale.US,"%02X",d[n+i]&255));}
        return b.toString();
    }
    static String version(byte[] d,int offset){
        int n=offset;
        while(n<d.length&&d[n]!=0)n++;
        String v=new String(d,offset,n-offset,StandardCharsets.US_ASCII);
        return v.matches("[a-zA-Z0-9.\\-+_]{1,23}")?v:"–";
    }
    static boolean response(byte[] b){return b!=null&&(b.length==64||b.length==104)&&b[0]==0&&b[1]==87&&b[2]==52;}
    static final class State {
        final String mac,version,battery;
        final int paired,outcome,op;
        private final byte[] identities;
        State(byte[] b){
            if(!response(b))throw new IllegalArgumentException();
            op=b[3]&255;outcome=b[4]&255;
            int mv=(b[5]&255)+((b[6]&255)<<8),level=b[7]&255;
            mac=addr(b,9);paired=b[15]&15;
            identities=Arrays.copyOfRange(b,16,40);
            version=version(b,40);
            battery=(mv>0?String.format(Locale.GERMANY,"%.2f V",mv/1000f):"–")+
                    (level>=1&&level<=100?" · "+level+" %":"")+
                    (b[8]==2?" · lädt":b[8]==1?" · lädt nicht":" · Ladestatus offen");
        }
        boolean has(int i){return i>=0&&i<4&&(paired&(1<<i))!=0;}
        String label(int i){return "Platz "+(i+1)+(has(i)?"   ·   "+addr(identities,i*6):"   ·   frei");}
        byte[] forget(int i){
            if(!has(i))throw new IllegalArgumentException();
            byte[] d=Arrays.copyOf(message(REMOVE),11);
            d[4]=(byte)i;System.arraycopy(identities,i*6,d,5,6);
            return d;
        }
    }
}
