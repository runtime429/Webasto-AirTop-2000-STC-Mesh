using System;
using System.Linq;
using System.Threading;

namespace W447 {
internal static class Tests {
    static void Check(bool yes,string msg){if(!yes)throw new Exception(msg);}
    static void WaitFor(Usb u,Func<bool> done,double timeout) {
        double end=u.Now+timeout;
        do{Thread.Sleep(40);u.Poll();if(done())return;}while(u.Now<end);
        throw new Exception("Timeout · Zustand "+u.State);
    }
    static void Delay(Usb u,double seconds){double end=u.Now+seconds;WaitFor(u,delegate{return u.Now>end;},seconds+1);}
    static void TestModel(){
        Heizung h=new Heizung();
        Action<string> log=Console.WriteLine;
        byte[] wake={0x24,4,0x50,0x30,0x3a,0x7a},start={0x24,5,0x2a,0x21,0x28,0x4a,0x48},measure={0x24,3,0x50,5,0x72};
        byte[] keep={0x24,4,0x44,0x2a,0,0x4e},stop={0x24,2,0x10,0x36};
        Check(Heizung.Hex(h.Reply(wake,0,log).Skip(6).ToArray())=="33 05 D0 3A 03 F5 2A 34 04 50 30 3A 6A 43 04 7F 50 11 79","Wake");
        Check(Heizung.Hex(h.Reply(start,1,log).Skip(7).ToArray())=="42 05 AA 21 28 4A AE"&&h.Running&&h.Until==2401,"Start");
        Check(Heizung.Hex(h.Reply(keep,16,log).Skip(6).ToArray())=="42 03 C4 00 85","Keep");
        byte[] a=h.Reply(measure,24,log).Skip(5).ToArray();
        Check(a.Length==13&&a[7]==1&&Heizung.Xor(a)==0&&a[5]*256+a[6]==12310,"Sensor");
        h.Reply(start,26,log);Check(h.Until==2426&&h.Flame,"Refresh");
        Check(Heizung.Hex(h.Reply(stop,29,log).Skip(4).ToArray())=="42 02 90 D0"&&!h.Running,"Stop");
        h.Tick(30);Check(h.Phase=="Nachlauf","Cool");
        h.Mode=2;Check(h.Reply(start,130,log).Length==7&&!h.Running,"Drop");
        h.Mode=4;Check(Heizung.Xor(h.Reply(wake,131,log))!=0,"XOR");
        h.Mode=0;h.Reply(start,140,log);h.Tick(186);Check(!h.Running,"Watchdog");
        start[6]^=1;Check(h.Reply(start,187,log).Length==0&&!h.Running,"invalid");
        Console.WriteLine("MODEL OK");
    }
    public static int Run(string[] args){
        try {
            if(args[0]=="--selftest"){TestModel();return 0;}
            using(Usb u=new Usb(delegate(string s){Console.WriteLine(DateTime.Now.ToString("HH:mm:ss.fff")+"  "+s);})){
                u.Open(args[1]);
                if(args[0]=="--listen"){Delay(u,150);return 0;}
                if(args[0]=="--faults"){
                    Check(u.State==0,"Not ready");
                    u.Model.Mode=1; u.Bench(1);
                    WaitFor(u,delegate{return u.State==2;},2);
                    WaitFor(u,delegate{return u.State==0;},20);
                    Check(!u.Model.Running,"Busy");
                    u.Model.Mode=4; u.Bench(1);
                    WaitFor(u,delegate{return u.State==3;},20);
                    WaitFor(u,delegate{return u.State==0;},10);
                    Check(u.Reason==5 && !u.Model.Running,"XOR");
                    u.Model.Mode=0; u.Bench(1);
                    WaitFor(u,delegate{return u.State==6;},24);
                    u.Bench(7); WaitFor(u,delegate{return u.State==10;},2);
                    Check(u.Reason==1 && u.Stops==0,"Takeover");
                    u.Bench(0);WaitFor(u,delegate{return u.State==0;},2);
                    Console.WriteLine("FAULTS OK");return 0;
                }
                Check(args[0]=="--test" && u.State==0,"Not ready");
                u.Bench(1);WaitFor(u,delegate{return u.State==6;},31);
                Delay(u,.55);u.Bench(4);WaitFor(u,delegate{return u.Samples==1;},2);
                WaitFor(u,delegate{return u.Keeps>0 && u.State==6;},18);
                Delay(u,.5);u.Bench(5,22,12);
                WaitFor(u,delegate{return u.Model.Target==22 && u.State==6;},4);
                Delay(u,.5);u.Bench(2);WaitFor(u,delegate{return u.State==10;},5);
                Check(!u.Model.Running && u.Reason==4 && u.Stops==1,"Stop ACK");
                u.Bench(0);WaitFor(u,delegate{return u.State==0;},2);
                Console.WriteLine("USB OK");
            }
            return 0;
        }catch(Exception e){Console.WriteLine(e);return 1;}
    }
}
}
