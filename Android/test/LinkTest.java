package de.vito.fernwaerme;
import static de.vito.fernwaerme.Wire.*;
import java.util.Arrays;
import java.nio.file.*;
final class LinkTest {
    static int checks;
    static void test(boolean b){if(!b)throw new AssertionError(checks+1);checks++;}
    static byte[] reply(Job j,int code){
        byte[] p=j.frame();p[2]=4;p[20]=(byte)code;return p;
    }
    public static void main(String[] args)throws Exception{
        for(int t=5;t<=35;t++){
            double a=Math.toRadians(DialScale.degrees(t));
            test(DialScale.at(130*Math.cos(a),130*Math.sin(a))==t);
            test(DialScale.limit(t,35)==t);
        }
        test(DialScale.limit(4,35)==5&&DialScale.limit(36,35)==35);
        test(DialScale.limit(0,120)==5&&DialScale.limit(125,120)==120);
        for(int duration:new int[]{5,20,40,60,90,120}){
            test(DialScale.limit(duration,120)==duration);
            test(new Job(ADJUST,24,duration,0).frame()[22]==duration);
        }
        test(Monitoring.elapsedLabel(-1).isEmpty());
        test(Monitoring.elapsedLabel(3120).endsWith("3,1 s"));
        test(Monitoring.elapsedLabel(22500).endsWith("22,5 s"));
        Job j=new Job(START,35,120,0);
        byte[] routed=new byte[104];routed[1]=87;routed[2]=52;routed[3]=1;
        routed[64]=1;routed[68]=2;routed[72]=7;
        Route route=new Route(routed,1);
        byte[] KEY=Arrays.copyOfRange(routed,72,104);int T114=2,XIAO=1;
        Files.write(Paths.get(args[0]),route.toRadio(j.frame()));
        byte[] p=j.frame();p[2]=2;p[8]=42;p[21]=24;
        j.receive(p,500);test(j.phase==1);p[21]=35;j.receive(p,600);test(j.phase==2);
        test(!j.confirm(2599));test(j.confirm(2600));test(!j.confirm(3000));
        p=reply(j,1);p[8]=41;test(j.receive(p,3500)==null);p[8]=42;
        test(j.receive(p,3700).active());test(j.receive(p,4000)==null);
        Job s=new Job(SAMPLE,24,40,0);p=s.frame();p[2]=2;p[8]=33;s.receive(p,1);s.confirm(2100);
        byte[] m=Arrays.copyOf(reply(s,6),32);m[28]=74;m[29]=1;m[30]=(byte)0xe0;m[31]=46;
        Result r=s.receive(m,5000);test(r.temp==24&&r.mv==12000&&r.flame==1);
        test(Monitoring.poll(true,false,true)==SAMPLE);
        test(Monitoring.poll(false,true,true)==SAMPLE);
        test(Monitoring.poll(false,false,true)==SAMPLE);
        test(Monitoring.poll(false,false,true)==SAMPLE);
        test(Monitoring.poll(false,false,false)==STATUS);
        Job cold=new Job(SAMPLE,24,40,0);
        byte[] init=cold.frame();init[2]=2;init[8]=33;cold.receive(init,20);
        test(cold.confirm(2020)&&cold.deadline==42020);
        byte[] resp=Arrays.copyOf(reply(cold,5),32);
        resp[28]=58;resp[29]=0;resp[30]=56;resp[31]=49;
        Result off=cold.receive(resp,32000);
        test(!off.active()&&off.temp==8&&off.mv==12600&&Monitoring.measured(off));
        test(Monitoring.temperatures(off).equals("Ist 8 °C"));
        test(Monitoring.delay(SAMPLE,off,false)==60000);
        History rec=new History();rec.accept(off,false,1,1);
        test(rec.current(2)==off&&!rec.last().join);
        rec.accept(r,false,30000,30000);test(!rec.last().join);
        off.temp=30;off.mv=11000;test(new Alerts().update(off).isEmpty());
        Job invalid=new Job(SAMPLE,24,40,0);
        init=invalid.frame();init[2]=2;init[8]=33;invalid.receive(init,20);invalid.confirm(2020);
        test(!Monitoring.measured(invalid.receive(Arrays.copyOf(reply(invalid,5),32),29000)));
        Job first=new Job(SAMPLE,24,40,0,true);
        test(first.frame()[8]=='R'&&first.frame()[9]=='5'&&first.frame()[10]==1);
        byte[] fast=Arrays.copyOf(reply(first,5),56);
        fast[28]=58;fast[29]=0;fast[30]=56;fast[31]=49;
        System.arraycopy("SIM-R5-2.7.26".getBytes("US-ASCII"),0,fast,32,13);
        test(first.receive(Arrays.copyOf(fast,32),500)==null);
        fast[18]^=1;test(first.receive(fast,501)==null);fast[18]^=1;
        fast[4]^=1;test(first.receive(fast,502)==null);fast[4]^=1;
        fast[20]=1;test(first.receive(fast,503)==null);fast[20]=5;
        test(!first.confirm(2500));
        Result snapshot=first.receive(fast,21800);
        test(snapshot.temp==8&&snapshot.mv==12600&&snapshot.firmware.equals("SIM-R5-2.7.26"));
        test(first.receive(fast,21801)==null&&!first.confirm(22000));
        for(int op:new int[]{STATUS,SAMPLE,INFO}){
            Job read=new Job(op,24,40,0);
            byte[] direct=Arrays.copyOf(reply(read,6),op==INFO?56:32);
            direct[21]=22;direct[22]=60;direct[24]=120;
            direct[28]=72;direct[29]=1;direct[30]=56;direct[31]=49;
            Result got=read.receive(direct,3250);
            test(got.active()&&got.target==22&&got.duration==60&&got.left==120);
            test(!read.confirm(3800)&&read.phase==4);
            test(Monitoring.measured(got)==(op==SAMPLE));
        }
        for(int op:new int[]{START,ADJUST,STOP}){
            Job control=new Job(op,24,40,0,true);
            test(!control.withVersion&&Arrays.equals(control.token,new byte[12]));
            test(control.receive(reply(control,1),700)==null&&control.phase==1);
            test(!control.confirm(2100));
        }
        Job expired=new Job(SAMPLE,24,40,0);
        test(expired.receive(Arrays.copyOf(reply(expired,5),32),40000)==null);
        Alerts a=new Alerts();String event=a.update(r);
        test(event.contains("Fernstart aktiv")&&event.contains("Sollwert")&&!event.contains("Flamme"));
        test(a.update(r).isEmpty());
        for(int flame:new int[]{0,1,-1,0,1}){
            r.flame=flame;test(a.update(r).isEmpty());
        }
        r.flame=0;r.mv=11000;
        test(a.update(r).equals("Spannung am Heizgerät niedrig")&&a.update(r).isEmpty());
        r.flame=1;test(a.update(r).isEmpty());
        test(!a.timeout().isEmpty()&&a.timeout().isEmpty());
        test(a.update(new Result(8,24,40,1,0)).contains("MultiControl"));
        test(a.update(new Result(7,24,40,2,0)).contains("W-Bus"));
        test(a.update(new Result(8,24,40,3,0)).contains("abgelaufen"));
        byte[] data=new PB().u(1,256).b(2,m).toByteArray();
        PB pkt=new PB().fix(1,T114).fix(2,XIAO).b(4,data).u(17,1).b(16,KEY);
        test(Arrays.equals(route.fromRadio(new Fields(new PB().b(2,pkt.toByteArray()).toByteArray())),m));
        pkt.u(14,1);test(route.fromRadio(new Fields(new PB().b(2,pkt.toByteArray()).toByteArray()))==null);
        pkt.u(14,0).b(16,new byte[32]);test(route.fromRadio(new Fields(new PB().b(2,pkt.toByteArray()).toByteArray()))==null);
        Decoder d=new Decoder();byte[] frame=null;
        for(int x:new int[]{0,148,195,255,255,148,195,0,2,12,34})frame=d.push(x);
        test(Arrays.equals(frame,new byte[]{12,34}));
        Job late=new Job(START,20,60,0);p=late.frame();p[2]=2;p[8]=23;
        late.receive(p,18000);test(late.phase==1);
        test(new Job(STOP,25,120,0).minutes==40);
        Local.Recovery link=new Local.Recovery();
        link.lost(0);test(!link.retry(5));
        link.good();link.lost(12345);test(link.retry(72344));link.lost(13000);
        test(!link.retry(72345));test(link.expired(72345));link.good();test(link.until==0);
        link.lost(30000);test(link.retry(89999)&&!link.retry(90000));
        test(link.backoff(89999)==1&&link.backoff(90001)==0);
        link.good();test(!link.expired(9999999)&&!link.retry(9999999));
        Local.Commands commands=new Local.Commands();
        for(int op:new int[]{START,ADJUST,STOP}){
            Job held=new Job(op,24,40,0);
            test(commands.offer(held));
            commands.reset();
            test(commands.take()==null);
            test(new Job(Monitoring.poll(true,true),24,40,5000).read());
            byte[] challenge=held.frame();challenge[2]=2;challenge[8]=33;
            held.receive(challenge,100);
            Job fresh=new Job(INFO,24,40,200);
            test(fresh.receive(challenge,300)==null&&!fresh.confirm(4000));
        }
        test(commands.offer(new Job(START,24,40,0)));
        test(!commands.offer(new Job(ADJUST,22,10,1)));
        test(commands.offer(new Job(STOP,24,40,2)));
        test(commands.take().command==STOP&&commands.take()==null);
        History keep=new History();
        Result pause=new Result(6,24,40,0,1800);
        pause.temp=24;pause.mv=12120;pause.flame=0;
        test(keep.axis(true).length==0&&!keep.old(0)&&keep.untilOld(0)==0);
        keep.accept(pause,false,1500,1700000000000L);
        String oldStamp=keep.timestamp();
        test(keep.axis(true)[0]==.5f&&keep.current(1500)==pause);
        test(keep.title(1500,24).equals("Ist 24 °C · Soll 24 °C"));
        keep.accept(null,false,1900,1700000000400L);
        test(keep.current(1900)==pause&&keep.last().temp==24);
        test(keep.untilOld(61499)==1&&!keep.old(61499));
        Result empty=new Result(6,24,40,0,1740);
        keep.accept(empty,true,40000,1700000038500L);
        test(keep.current(40000)==null&&keep.last().temp==24&&keep.points.size()==1);
        test(keep.old(61500)&&keep.untilOld(61500)==0&&keep.current(61500)==null);
        test(keep.title(61500,24).equals("Zuletzt 24 °C · Soll 24 °C"));
        keep.accept(null,true,80000,1700000078500L);
        test(keep.last().temp==24&&keep.timestamp().equals(oldStamp));
        keep.accept(new Result(5,24,40,0,0),false,100000,1700000098500L);
        test(keep.title(145000,0).equals("Zuletzt 24 °C")&&keep.points.size()==1);
        Result fresh=new Result(6,24,40,0,1550);fresh.temp=23;fresh.mv=12310;fresh.flame=1;
        keep.accept(fresh,false,301500,1700000300000L);
        test(!keep.old(301500)&&!keep.last().join&&keep.hasBreak&&keep.points.size()==2);
        keep.accept(fresh,false,331500,1700000330000L);
        test(keep.last().join&&keep.title(331500,24).startsWith("Ist 23 °C"));
        float[] real=keep.axis(false),compact=keep.axis(true);
        test(real[0]==0&&real[2]==1&&compact[0]==0&&compact[2]==1);
        test(Math.abs(real[1]-300f/330)<.0001f&&compact[1]==.5f);
        test(keep.points.get(1).elapsed==301500&&!keep.points.get(1).join);
        keep.clear();test(keep.last()==null&&keep.title(500000,0).equals("Ist –"));
        test(Monitoring.RETRY_MS>20000&&Monitoring.RETRY_MS==21000);
        for(int detail=0x81;detail<=0x8e;detail++){
            Job rd=new Job(SAMPLE,24,40,0);
            byte[] err=Arrays.copyOf(reply(rd,5),32);
            err[28]=(byte)255;err[29]=(byte)detail;
            Result no=rd.receive(err,2800);
            test(no!=null&&no.code==5&&no.readError==detail&&!Monitoring.measured(no));
            test(Monitoring.retry(SAMPLE,no,false,false)==(detail!=0x8d));
            test(!Monitoring.retry(SAMPLE,no,false,true));
            test(!Monitoring.readFailure(detail).equals(Monitoring.readFailure(0)));
            test(Monitoring.readNotice(no,true).endsWith("21 s"));
        }
        for(int fl:new int[]{0,1,128,143,255}){
            Job rd=new Job(SAMPLE,24,40,0);
            byte[] err=Arrays.copyOf(reply(rd,5),32);
            err[28]=(byte)255;err[29]=(byte)fl;
            Result no=rd.receive(err,2800);
            test(no.readError==0&&!Monitoring.measured(no));
        }
        for(boolean wasActive:new boolean[]{false,true}){
            test(Monitoring.retry(SAMPLE,null,wasActive,false));
            test(Monitoring.retry(SAMPLE,empty,wasActive,false));
            test(!Monitoring.retry(SAMPLE,empty,wasActive,true));
            test(!Monitoring.retry(SAMPLE,pause,wasActive,false));
            test(!Monitoring.retry(SAMPLE,null,wasActive,true));
            for(int op:new int[]{START,ADJUST,STOP,INFO,STATUS}){
                test(!Monitoring.retry(op,null,wasActive,false));
                test(!Monitoring.retry(op,empty,wasActive,false));
            }
        }
        test(Monitoring.retry(SAMPLE,new Result(5,24,40,0,0),false,false));
        test(!Monitoring.retry(SAMPLE,new Result(5,24,40,0,0),true,false));
        test(!Monitoring.retry(SAMPLE,new Result(8,24,40,0,0),false,false));
        History hist=new History();
        Result dataPoint=new Result(6,24,120,0,7200);
        dataPoint.temp=14;dataPoint.flame=1;dataPoint.mv=12400;
        test(hist.last()==null&&hist.current(0)==null);
        for(int i=0;i<360;i++)hist.accept(dataPoint,false,i*30000L,1700000000000L+i*30000L);
        long lastSample=359*30000L;
        test(hist.points.size()==360&&!hist.points.get(0).join&&hist.last().join&&!hist.hasBreak);
        test(hist.current(lastSample+30000)==dataPoint&&hist.current(lastSample+95000)==null);
        String stamp=hist.timestamp();test(stamp.length()==8);
        hist.gap();test(hist.current(lastSample+1)==null&&hist.timestamp().equals(stamp));
        hist.accept(dataPoint,false,lastSample+2000,1700010802000L);
        test(hist.points.size()==361&&!hist.last().join&&hist.hasBreak);
        hist.accept(dataPoint,false,lastSample+3000,1700010803000L);
        test(hist.last().join);
        hist.accept(null,true,lastSample+4000,1700010804000L);
        hist.accept(dataPoint,false,lastSample+5000,1700010805000L);
        test(!hist.last().join&&hist.last().temp==14&&hist.last().mv==12400);
        hist.accept(new Result(2,24,40,4,0),false,lastSample+6000,1700010806000L);
        test(hist.current(lastSample+6000)==null&&hist.points.size()==363);
        hist.accept(dataPoint,false,lastSample+7000,1700010807000L);test(!hist.last().join);
        hist.accept(dataPoint,false,lastSample+102000,1700010902000L);test(!hist.last().join);
        hist.clear();test(!hist.hasBreak&&hist.points.isEmpty()&&hist.timestamp().equals("–"));
        test(Arrays.equals(Local.arm("147258"),new byte[]{0,87,52,2,49,52,55,50,53,56}));
        try{Local.arm("000000");throw new AssertionError();}catch(IllegalArgumentException ok){checks++;}
        byte[] ctrl=Arrays.copyOf(Local.message(1),64);
        ctrl[15]=15;ctrl[7]=81;ctrl[8]=2;
        for(int i=0;i<24;i++)ctrl[16+i]=(byte)i;
        Local.State overview=new Local.State(ctrl);
        test(overview.battery.contains("81 %")&&overview.battery.contains("lädt"));
        for(int i=0;i<4;i++){test(overview.has(i));byte[] unpair=overview.forget(i);
            test(unpair.length==11&&unpair[3]==3&&unpair[4]==i&&unpair[5]==6*i&&unpair[10]==6*i+5);}
        test(!overview.has(4));test(!Local.response(new byte[8]));
        Job info=new Job(INFO,24,40,0);
        p=info.frame();p[2]=2;p[8]=5;info.receive(p,900);
        test(info.confirm(3100));
        p=Arrays.copyOf(reply(info,5),56);
        System.arraycopy("2.7.26".getBytes(),0,p,32,6);
        test(info.receive(Arrays.copyOf(p,32),3200)==null);
        test(info.receive(p,3400).firmware.equals("2.7.26"));
        Monitoring monitor=new Monitoring();
        test(Monitoring.poll(true,false)==INFO);
        test(Monitoring.poll(false,false)==STATUS);
        Result idle=new Result(5,24,40,0,0), heating=new Result(6,24,40,0,2399);
        test(Monitoring.delay(STATUS,idle,false)==60000);
        for(int cmd:new int[]{START,ADJUST,STATUS,INFO}){
            Result on=new Result(cmd==START||cmd==ADJUST?1:6,24,40,0,2399);
            test(Monitoring.delay(cmd,on,false)==2500);
            test(Monitoring.poll(false,on.active())==SAMPLE);
        }
        test(Monitoring.delay(SAMPLE,heating,true)==30000);
        for(int i=1;i<=6;i++){
            test(monitor.warn(SAMPLE,heating)==(i==3));
            test(Monitoring.poll(false,heating.active())==SAMPLE);
            test(Monitoring.label(heating).contains("Ist –"));
        }
        heating.mv=12310;heating.temp=-7;
        test(!monitor.warn(SAMPLE,heating));
        test(Monitoring.label(heating).contains("Ist -7 °C · Soll 24 °C · 40 min"));
        heating.temp=0;test(Monitoring.temperatures(heating).startsWith("Ist 0 °C"));
        test(!Monitoring.measured(null)&&!Monitoring.measured(idle));
        test(!Monitoring.label(idle).contains("Ist"));
        test(Monitoring.strength(-130)==0&&Monitoring.strength(-140)==0);
        test(Monitoring.strength(-90)==50&&Monitoring.strength(-70)==75);
        test(Monitoring.strength(-50)==100&&Monitoring.strength(-40)==100);
        test(Monitoring.strength(0)==-1&&Monitoring.strength(5)==-1);
        test(!Monitoring.reception(-1).contains("%"));
        for(int v=-130;v< -50;v++)test(Monitoring.strength(v)<=Monitoring.strength(v+1));
        float mm=1910f/(778-44);
        float rear=VitoL1.position(430),front=VitoL1.position(1626);
        test(Math.abs((VitoL1.position(1934)-VitoL1.position(120))*mm-4895)<.01f);
        test(Math.abs((front-rear)*mm-3200)<.01f);
        test(Math.abs(rear*mm-800)<.01f);
        test(Math.abs((VitoL1.WIDTH-front)*mm-895)<.01f);
        for(int hub:new int[]{430,1626})
            test(Math.abs(VitoL1.position(hub+140)-VitoL1.position(hub-140)-280)<.001f);
        test(VitoL1.position(820)>VitoL1.position(605)&&VitoL1.position(820)<VitoL1.position(1028));
        System.out.println("PASS "+checks+" Java checks");
    }
}
