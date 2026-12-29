package de.vito.fernwaerme;

import java.util.Arrays;
import static de.vito.fernwaerme.Wire.*;

public final class SenderHandshakeTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static boolean get(byte[] frame){return Arrays.equals(frame,Local.message(Local.GET));}
    private static Fields complete(int id){return new Fields(new PB().u(7,id).toByteArray());}
    private static Fields identity(int node){
        return new Fields(new PB().b(3,new PB().u(1,node).toByteArray()).toByteArray());
    }
    private static int config(byte[] request){
        Fields f=new Fields(request);
        check(f.n[3]!=0&&Arrays.equals(request,new PB().u(3,f.n[3]).toByteArray()));
        return f.n[3];
    }

    public static void main(String[] args){
        SenderHandshake h=new SenderHandshake(true,0);
        check(get(h.request(0))&&h.request(899)==null&&get(h.request(900)));
        check(!h.profile(Local.KEEP,910)&&!h.profile(Local.GET,920));
        int id=config(h.request(920));
        h.config(identity(123),930);
        h.config(complete(id^1),935);
        check(!h.profile(Local.GET,940)&&h.request(4119)==null);
        // Missing configuration completion. The previous identity must be discarded.
        int retry=config(h.request(4130));
        check(h.sender()==0);
        h.config(complete(retry),4140);
        check(h.request(4150)==null);
        int fresh=config(h.request(4450));
        h.config(identity(456),4500);
        Fields node=new Fields(new PB().b(4,new byte[30]).toByteArray());
        for(int i=1;i<=5;i++){
            long now=4500+i*2500;
            h.config(node,now);
            check(!h.stalled(now)&&h.request(now)==null);
        }
        h.config(complete(fresh),17100);
        check(!h.profile(Local.GET,17100));
        check(get(h.request(17101))&&!h.profile(Local.KEEP,17102));
        check(h.request(18000)==null&&get(h.request(18001)));
        check(h.profile(Local.GET,18002)&&h.sender()==456);
        check(!h.profile(Local.GET,18003)&&h.request(40000)==null&&!h.stalled(40000));

        SenderHandshake.Opening opening=new SenderHandshake.Opening();
        check(opening.begin(100));
        SenderHandshake cold=new SenderHandshake(true,100);
        for(int i=0;i<8;i++)check(get(cold.request(100+i*900)));
        check(!cold.stalled(8099)&&cold.stalled(8100)&&opening.retry(8100));
        check(opening.begin(8750)&&opening.retry(8800)&&opening.begin(9450));
        check(!opening.retry(9500)&&!opening.begin(10150));
        check(!opening.expired(30099)&&opening.expired(30100));
        SenderHandshake.Opening late=new SenderHandshake.Opening();
        check(late.begin(5000)&&!late.retry(34500)&&!late.begin(35000));

        // Bluetooth goes straight to the configuration and has no USB retries.
        SenderHandshake ble=new SenderHandshake(false,500);
        int nonce=config(ble.request(500));
        check(!ble.stalled(19000)&&ble.request(19000)==null);
        ble.config(identity(999),19010);
        ble.config(complete(nonce),19020);
        check(get(ble.request(19030))&&ble.request(20930)==null&&ble.profile(Local.GET,20950));
        System.out.println("PASS delayed USB startup, dropped replies, nonce, profile, long config, bounded reopen and Bluetooth");
    }
}
