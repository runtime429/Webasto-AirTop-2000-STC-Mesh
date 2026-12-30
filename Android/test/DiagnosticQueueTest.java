package de.vito.fernwaerme;

import static de.vito.fernwaerme.Wire.*;
import static de.vito.fernwaerme.DiagnosticQueue.*;
import java.util.Arrays;

public final class DiagnosticQueueTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static byte[] reply(Job job,int length,int state){
        byte[] b=Arrays.copyOf(job.frame(),length);
        b[2]=4;b[20]=(byte)state;return b;
    }
    public static void main(String[] args){
        DiagnosticQueue queue=new DiagnosticQueue();
        queue.offer(TIME,1000);
        check(queue.busy()&&queue.label(1000,true).contains("laufende Messung"));
        queue.measured(1500);
        queue.offer(TIME,2000);queue.offer(FAULTS,2000);
        check(!queue.canAdd(BOTH)&&queue.label(2500,false).contains("19 s"));
        check(queue.take(21499,17,false)==null);
        Job j=queue.take(21500,17,false);
        check(j.command==HOURS&&j.token[6]==1&&j.deadline==76500);
        byte[] waiting=reply(j,32,0);
        waiting[28]=17;waiting[29]=2;waiting[30]=17;
        waiting[8]^=1;check(j.receive(waiting,21600)==null);waiting[8]^=1;
        waiting[30]=18;check(j.receive(waiting,21600)==null);waiting[30]=17;
        Result info=j.receive(waiting,21600);
        check(info.waitStage==2&&j.phase==1&&j.deadline==76500);
        queue.progress(info,21600);
        check(queue.label(22500,false).contains("Busruhe · 17 s"));
        check(queue.label(23600,false).contains("15 s"));
        byte[] combined=reply(j,95,5);combined[29]=8;combined[36]=29;
        combined[37]=17;combined[38]=1;
        check(j.receive(Arrays.copyOf(combined,93),41000)==null);
        combined[30]=60;check(j.receive(combined,41000)==null);combined[30]=3;
        Result result=j.receive(combined,41000);
        check(result.diagnostic.length==8&&result.extraFaults.length==59);
        String text=queue.finish(HOURS,result,41000);
        check(!queue.busy()&&text.contains("8 h 03 min")&&text.contains("Fehlerspeicher")&&text.contains("0x11"));
        check(j.receive(combined,41001)==null);
        queue.offer(BOTH,41002);
        check(queue.take(60000,17,false)==null);
        j=queue.take(61000,17,false);
        check(queue.finish(HOURS,j.receive(reply(j,37,5),79000),79000).contains("leeren"));
        queue.reset();queue.offer(BOTH,0);
        j=queue.take(0,16,false);
        check(j.receive(reply(j,37,5),1)==null);
        check(queue.finish(HOURS,j.receive(reply(j,40,5),20000),20000)==null);
        check(queue.take(39999,16,false)==null);
        j=queue.take(40000,16,false);
        check(j.command==ERRORS&&queue.finish(ERRORS,j.receive(reply(j,33,5),41000),41000).contains("leeren"));
        queue.reset();queue.offer(BOTH,0);
        j=queue.take(1,17,true);check(j.token[6]==0);
        byte[] missing=reply(j,32,6);missing[29]=(byte)0x82;
        check(queue.finish(HOURS,j.receive(missing,400),400)==null);
        check(queue.take(21399,17,true)==null);
        j=queue.take(21400,17,true);
        missing=reply(j,32,6);missing[29]=(byte)0x81;
        check(queue.finish(HOURS,j.receive(missing,22000),22000).contains("beschäftigt"));
        check(!queue.busy());
        queue.offer(FAULTS,30000);check(queue.expired(180000));
        queue.reset();check(!queue.busy()&&queue.take(190000,17,true)==null);
        System.out.println("PASS diagnosis queue, idle bundle, wait and bus countdown, maximum faults, R16 fallback, retry bounds, cancellation");
    }
}
