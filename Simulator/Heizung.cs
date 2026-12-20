using System;
using System.Linq;
using System.IO;

namespace W447 {
internal class Heizung {
    public double Room=8, Supply=12.6, Target=24, Until, Start, LastKeep, Cool, Last;
    public bool Running, Flame;
    public int Mode;
    public string Phase="Bereit";
    public double Volts { get {return Supply-(Running?(Flame?.29:.48):0);} }
    public void Stop(double now) {
        if(Running) Cool=now+90;
        Running=Flame=false; Until=0;
    }
    public void Tick(double now) {
        double dt=Math.Max(0,now-Last); Last=now;
        if(Running && (now>=Until || now-LastKeep>45))Stop(now);
        if(Running && now-Start>=20) {
            if(Room>=Target+.5) Flame=false;
            else if(Room<=Target-.5) Flame=true;
        }
        Room+=dt*((Flame?.032:0)-.00038*(Room-8));
        Phase=Running?(now-Start<20?"Vorglühen":Flame?"Heizbetrieb":"Regelpause"):now<Cool?"Nachlauf":"Bereit";
    }
    public static byte Xor(byte[] b) { byte n=0; foreach(byte v in b)n^=v; return n; }
    public static byte[] Frame(params byte[] b) {return b.Concat(new byte[]{Xor(b)}).ToArray();}
    public static string Hex(byte[] b) {return BitConverter.ToString(b).Replace("-"," ");}
    public static byte[] Takeover=Frame(0x34,4,0x44,0x2a,0);
    public byte[] Reply(byte[] q,double now,Action<string> log) {
        Tick(now);
        byte[] a;
        if(q.Length<4||q[0]!=0x24||q.Length!=q[1]+2||Xor(q)!=0) {
            log("Ungültiges Telegramm");return new byte[0];
        }
        string name;
        if(q.SequenceEqual(Frame(0x24,4,0x50,0x30,0x3a))){
            name="Aufwecken";
            a=Frame(0x33,5,0xd0,0x3a,3,0xf5).Concat(Frame(0x34,4,0x50,0x30,0x3a)).Concat(Frame(0x43,4,0x7f,0x50,0x11)).ToArray();
        }else if(q.Length==7 && q[2]==0x2a && q[3]==0x21 && q[4]>=5 && q[4]<=120 && q[5]>=55 && q[5]<=85){
            name=(Running?"Ändern":"Start")+"  "+(q[5]-50)+" °C / "+q[4]+" min";
            a=Frame(0x42,5,0xaa,0x21,q[4],q[5]);
        }else if(q.SequenceEqual(Frame(0x24,4,0x44,0x2a,0))){
            name="Keep-alive";a=Frame(0x42,3,0xc4,0);
        }else if(q.SequenceEqual(Frame(0x24,3,0x50,5))){
            name="Messwerte"; int mv=(int)Math.Round(1000*Volts);
            a=Frame(0x42,11,0xd0,5,(byte)Math.Round(Room+50),(byte)(mv>>8),(byte)mv,(byte)(Flame?1:0),0,0,0,0);
        }else if(q.SequenceEqual(Frame(0x24,2,0x10))){
            name="Stopp";a=Frame(0x42,2,0x90);
        }else {log("Unbekannt  "+Hex(q)); return q;}
        log("T114  →  "+name+"    "+Hex(q));
        if(Mode==2 || (Mode==3 && q[2]==0x44)) {log("SIM   ×  Antwort unterdrückt");return q;}
        if(q[2]==0x2a){
            if(!Running)Start=now;
            Running=true;Target=q[5]-50;Until=now+60*q[4];LastKeep=now;
        }else if(q[2]==0x44 && Running) LastKeep=now;
        else if(q[2]==0x10)Stop(now);
        if(Mode==4)a[a.Length-1]^=1;
        log("SIM   ←  "+Hex(a)+(Mode==4?"   XOR-Fehler":""));
        return q.Concat(a).ToArray();
    }
}
}
