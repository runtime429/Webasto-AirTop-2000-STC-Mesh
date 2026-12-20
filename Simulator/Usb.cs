using System;
using System.IO;
using System.IO.Ports;
using System.Diagnostics;
using System.Text;
using System.Linq;
using System.Threading;
using System.Collections.Concurrent;

namespace W447 {
internal sealed class Usb : IDisposable {
    SerialPort port;
    readonly byte[] id=Guid.NewGuid().ToByteArray().Take(4).ToArray();
    readonly Stopwatch clock=Stopwatch.StartNew();
    public double Now {get{return clock.Elapsed.TotalSeconds;}}
    public bool Live;
    public double Entered;
    public Action<string> Log;
    public Heizung Model=new Heizung();
    public int State=-1, Reason, Count, LastRadio=-1, Samples, Keeps, Stops;
    public string Radio="Noch kein Funkbefehl";
    public static string[] States={"Ruhe","Mithören","Busprüfung · 17 s","Aufwecken","Startfreigabe","Start läuft","Aktiv","Ändern","Keep-alive","Stoppen","Sperrzeit · 5 min","Störung"};
    public static string[] Reasons={"","Übernahme","Busfehler","Zeit abgelaufen","Stopp bestätigt","Start fehlgeschlagen"};
    public static string[] Commands={"–","Start","Stopp","Status","Messung","Änderung","Info"};
    static string[] phases={"–","Anfrage","Prüfung","Bestätigung","Ergebnis"};
    static string[] outcomes={"offen","angenommen","gestoppt","belegt","Fehler","inaktiv","aktiv","unklar","Sperrzeit"};
    public static string Name(string[] names,int i){return i>=0&&i<names.Length?names[i]:"?";}
    public Usb(Action<string> log){Log=log;}
    public void Open(string name){
        port=new SerialPort(name,115200,Parity.None,8,StopBits.One);
        port.ReadTimeout=100;port.WriteTimeout=500;port.DtrEnable=true;port.RtsEnable=true;port.Open();
        Thread.Sleep(150);port.DiscardInBuffer();
        Request(0,0);
        Request(1,0);Live=true;
        Log("USB   ·  T114 erkannt, reine Simulation");
        Thread.Sleep(90);Poll();
    }
    byte[] Request(byte op,int ticket,params byte[] data) {
        byte[] raw=new byte[15+data.Length];
        raw[0]=0x94;raw[1]=0xc3;raw[3]=(byte)(11+data.Length);
        raw[5]=87;raw[6]=83;raw[7]=1;raw[8]=op;
        id.CopyTo(raw,9);raw[13]=(byte)ticket;raw[14]=(byte)(ticket>>8);data.CopyTo(raw,15);
        port.Write(raw,0,raw.Length);
        double deadline=Now+(op==0?3:1.55);
        byte[] b=new byte[44]; int n=0;
        while(Now<deadline){
            int c;
            try {c=port.ReadByte();} catch(TimeoutException){continue;}
            if(c<0)break;
            if((n==0&&c!=148)||(n==1&&c!=195)||(n==2&&c!=0)||(n==3&&c!=40)){
                n=c==148?1:0;continue;
            }
            b[n++]=(byte)c;
            if(n!=44)continue;
            n=0;
            if(b[4]!=0||b[5]!=87||b[6]!=83||b[7]!=1||b[8]!=op||
                !b.Skip(10).Take(4).SequenceEqual(id)||Encoding.ASCII.GetString(b,32,12)!="W447-USB-SIM")continue;
            if(b[9]==2 && op>=6){Log("USB   ·  Aktion momentan gesperrt");return null;}
            if(b[9]!=0)throw new IOException("Sitzung nicht verfügbar (Code "+b[9]+"). Bitte neu verbinden.");
            return b.Skip(4).ToArray();
        }
        throw new IOException(op==0?"Keine W447-Simulator-Kennung. Anschluss und Firmware prüfen.":"USB-Antwort fehlt. Bitte neu verbinden.");
    }
    public void Poll(){
        byte[] p=Request(2,0,(byte)(Model.Mode==1?1:0));
        if((p[11]&2)==0 || p[20]>7)throw new IOException("Ungültige Sitzung");
        int serial=BitConverter.ToUInt16(p,17);
        if(LastRadio!=serial && p[14]>0){
            Radio=Name(Commands,p[14])+" · "+Name(phases,p[15])+(p[15]==4?" · "+Name(outcomes,p[16]):"");
            Log("LoRa  ·  "+Radio);Count++;
        }
        LastRadio=serial;
        if(State!=p[10]||Reason!=p[19]){
            if(State!=p[10])Entered=Now;
            State=p[10];Reason=p[19];
            Log("T114  ·  "+Name(States,State)+(Reason>0?" · "+Name(Reasons,Reason):""));
        }
        Model.Tick(Now);
        if(p[20]==0)return;
        byte[] q=p.Skip(21).Take(p[20]).ToArray();
        byte[] a=Model.Reply(q,Now,Log);
        Request(3,BitConverter.ToUInt16(p,12),a);
        if(q.Length>=4){
            if(q[2]==0x44)Keeps++;
            if(q[2]==0x10)Stops++;
            if(q[2]==0x50 && q[3]==5)Samples++;
        }
    }
    public void Bench(int cmd,int t=24,int m=40){
        if(cmd==7){if(Request(7,0,Heizung.Takeover)!=null)Log("SIM   ·  Übernahme durch MultiControl");return;}
        if(cmd==0){
            Request(4,0);Model.Stop(Now);Model.Cool=0;Model.Mode=0;Radio="Noch kein Funkbefehl";Log("USB   ·  Simulation zurückgesetzt");return;
        }
        if(Request(6,0,(byte)cmd,(byte)t,(byte)m)!=null)Log("PC    ·  "+Name(Commands,cmd)+" angefordert");
    }
    public void Dispose(){
        if(port==null)return;
        try{if(Live && port.IsOpen)Request(5,0);}catch(Exception){}
        Live=false;
        try{port.Dispose();}catch(Exception){}
    }
}
}
