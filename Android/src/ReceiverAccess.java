package de.vito.fernwaerme;

import java.util.Arrays;

// A radio grant, the current transport and the Android bond are independent.
final class ReceiverAccess {
    static final long WINDOW=21600000L;
    static long remaining(long end,long now){
        long left=end-now;
        return left>0&&left<=WINDOW?left:0;
    }
    static boolean resume(boolean chosen,long end,long now){return chosen&&remaining(end,now)>0;}
    private Wire.Result grant;
    private long end;
    synchronized void clear(){
        if(grant!=null){Arrays.fill(grant.proof,(byte)0);grant.pin=null;grant=null;}
        end=0;
    }
    private static Wire.Result copy(Wire.Result source){
        Wire.Result r=new Wire.Result(1,24,40,0,0);
        r.address=source.address;r.pin=source.pin;r.proof=source.proof.clone();return r;
    }
    synchronized void remember(Wire.Result r,long until){
        clear();grant=copy(r);end=until;
    }
    synchronized Wire.Result get(long now){
        if(remaining(end,now)==0)clear();
        return grant==null?null:copy(grant);
    }
    synchronized long expires(){return end;}

    // Only the matching successful OFF acknowledgement may schedule a new PIN.
    static final class Renewal {
        private Wire.Job close;
        private long reopen;
        synchronized void reset(){close=null;reopen=0;}
        synchronized void arm(Wire.Job request){
            if(request.command!=Wire.BT_OFF)throw new IllegalArgumentException();
            reset();close=request;
        }
        synchronized boolean answered(Wire.Job job,int code,long now){
            boolean approved=close!=null&&job==close&&code==1;
            reset();
            if(approved)reopen=now+1800;
            return approved;
        }
        synchronized Wire.Job next(long now){
            if(reopen==0||now<reopen)return null;
            reopen=0;return new Wire.Job(Wire.BT_ON,24,40,now);
        }
    }
}
