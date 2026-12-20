using System;
using System.IO.Ports;
using System.Windows.Forms;
using System.Drawing;
using System.Threading;
using System.Collections.Concurrent;
using System.Diagnostics;
using System.Linq;

namespace W447 {
internal class Simulator : Form {
    static Color ink=Color.FromArgb(22,48,55), pale=Color.FromArgb(239,244,243), muted=Color.FromArgb(74,99,104), teal=Color.FromArgb(0,116,106), hot=Color.FromArgb(192,71,22), white=Color.White;
    Label link,phase,temp,volt,flame,left,target,state,radio,foot,reason;
    ComboBox ports,mode;
    NumericUpDown setTemp,mins,ambient,battery;
    Button connect,start,sample,change,stop,reset,take;
    ListBox events;
    Thread thread;
    volatile bool quit;
    ConcurrentQueue<Action<Usb>> jobs=new ConcurrentQueue<Action<Usb>>();
    string title="W447   /   Webasto-Simulator";
    Font F(float size,bool bold=false){return new Font("Segoe UI",size,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Point);}
    T Place<T>(Control parent,T c,int x,int y,int w,int h) where T:Control{
        c.SetBounds(x,y,w,h);parent.Controls.Add(c);return c;
    }
    Panel Block(int x,int y,int w,int h,Color color){return Place(this,new Panel{BackColor=color},x,y,w,h);}
    Label L(Control p,string s,int x,int y,int w,int h,float size,Color color,bool bold=false){
        return Place(p,new Label{Text=s,Font=F(size,bold),ForeColor=color,TextAlign=ContentAlignment.MiddleLeft,AutoEllipsis=true},x,y,w,h);
    }
    Button B(Control p,string s,int x,int y,int w,Color color,Action action){
        Button b=Place(p,new Button{Text=s,BackColor=color,ForeColor=color==pale?ink:white,FlatStyle=FlatStyle.Flat,Font=F(10,true),Cursor=Cursors.Hand},x,y,w,35);
        b.FlatAppearance.BorderSize=0;b.Click+=delegate{action();};return b;
    }
    ComboBox Pick(Control p,int x,int y,int w){
        return Place(p,new ComboBox{Font=F(11),DropDownStyle=ComboBoxStyle.DropDownList},x,y,w,30);
    }
    NumericUpDown Num(Control p,int x,int y,int w,int min,int max,decimal val,int dec=0){
        return Place(p,new NumericUpDown{Font=F(11),Minimum=min,Maximum=max,Value=val,DecimalPlaces=dec,Increment=dec>0?.1M:1M},x,y,w,32);
    }
    Label Metric(Panel p,string name,int x,int width){
        L(p,name,x,13,width,20,9,muted,true);
        return L(p,"–",x,34,width,44,19,ink,true);
    }
    void Ports(){
        string was=ports.Text;
        ports.Items.Clear();ports.Items.AddRange(SerialPort.GetPortNames());
        ports.SelectedIndex=ports.Items.IndexOf(was);
    }
    public Simulator(bool auto){
        Text=title;Font=F(10);BackColor=pale;ForeColor=ink;
        AutoScaleMode=AutoScaleMode.None;
        ClientSize=new Size(942,676);FormBorderStyle=FormBorderStyle.FixedSingle;
        StartPosition=FormStartPosition.CenterScreen;MaximizeBox=false;
        Panel bar=Block(0,0,942,80,ink);
        L(bar,"W447    /    STANDHEIZUNG",21,8,388,23,9,Color.FromArgb(131,220,199),true);
        L(bar,"Webasto-Simulator",19,25,382,47,21,white,true);
        link=L(bar,"Getrennt",440,20,245,40,11,white,true);
        ports=Pick(bar,686,27,96);Ports();ports.DropDown+=delegate{Ports();};
        connect=B(bar,"Verbinden",794,22,128,teal,delegate{if(thread==null)OpenPort();else{quit=true;connect.Enabled=false;}});
        Panel read=Block(20,96,902,91,white);
        phase=Metric(read,"HEIZUNG",16,213);
        temp=Metric(read,"ISTWERT",240,123);
        target=Metric(read,"SOLLWERT",370,110);
        volt=Metric(read,"SPANNUNG",493,123);
        flame=Metric(read,"FLAMME",632,99);
        left=Metric(read,"RESTZEIT",746,147);
        Panel receiver=Block(20,199,902,66,white);
        L(receiver,"T114",16,6,180,21,9,muted,true);
        state=L(receiver,"–",15,23,230,35,12,teal,true);
        L(receiver,"LETZTER FUNKBEFEHL",254,6,325,21,9,muted,true);
        radio=L(receiver,"–",253,23,400,35,11,ink,true);
        L(receiver,"ABSCHALTGRUND",663,6,215,21,9,muted,true);
        reason=L(receiver,"–",662,23,225,35,11,ink,true);
        Panel settings=Block(20,277,324,354,white);
        L(settings,"Heizungsmodell",15,9,280,29,13,ink,true);
        L(settings,"Istwert setzen · °C",16,41,148,22,9,muted);
        L(settings,"Batterie in V",171,41,140,22,9,muted);
        ambient=Num(settings,16,65,136,-30,65,8);
        battery=Num(settings,171,65,137,8,16,12.6M,1);
        ambient.ValueChanged+=delegate{int v=(int)ambient.Value;Submit(u=>u.Model.Room=v);};
        battery.ValueChanged+=delegate{double v=(double)battery.Value;Submit(u=>u.Model.Supply=v);};
        mode=Pick(settings,16,104,292);
        mode.Items.AddRange(new string[]{"Normalbetrieb","Bus belegt","Keine Antwort","Keep-alive ohne Antwort","Prüfsumme falsch"});
        mode.SelectedIndex=0;
        mode.SelectedIndexChanged+=delegate{int i=mode.SelectedIndex;string s=mode.Text;Submit(u=>{u.Model.Mode=i;u.Log("SIM   ·  "+s);});};
        take=B(settings,"MultiControl übernimmt",16,140,292,pale,()=>Bench(7));
        L(settings,"Lokaler Test über USB",15,185,298,29,13,ink,true);
        L(settings,"Sollwert in °C",16,214,140,19,9,muted);L(settings,"Dauer in min",171,214,140,19,9,muted);
        setTemp=Num(settings,16,235,136,5,35,24);mins=Num(settings,171,235,137,5,120,40);
        start=B(settings,"Prüfstart",16,270,94,teal,()=>Bench(1));
        change=B(settings,"Ändern",115,270,94,pale,()=>Bench(5));
        stop=B(settings,"Stopp",214,270,94,hot,()=>Bench(2));
        sample=B(settings,"Messen",16,310,94,pale,()=>Bench(4));
        reset=B(settings,"Test zurücksetzen",115,310,193,pale,delegate{mode.SelectedIndex=0;Bench(0);});
        Panel trace=Block(356,277,566,354,white);
        L(trace,"Funk und virtueller W-Bus",15,7,385,34,13,ink,true);
        B(trace,"Leeren",456,8,94,pale,delegate{events.Items.Clear();});
        events=Place(trace,new ListBox{BorderStyle=BorderStyle.None,ForeColor=ink,Font=new Font("Consolas",9.5f),HorizontalScrollbar=true,IntegralHeight=false},16,54,534,288);
        foot=L(this,"Nur Simulation   ·   Fahrzeugbus deaktiviert   ·   Modellwerte bleiben im Arbeitsspeicher",20,636,904,35,10,muted,true);
        Enable(false,-1);
        Shown+=delegate{if(auto && ports.SelectedIndex>=0)OpenPort();};
        FormClosing+=delegate{quit=true;};
    }

    void Enable(bool ready,int s){
        start.Enabled=ready&&(s==0||s==6);
        sample.Enabled=change.Enabled=ready&&s==6;
        stop.Enabled=ready&&s>=1&&s<=8;
        take.Enabled=ready&&s>=2&&s<=8;
        reset.Enabled=ready;
    }
    void Submit(Action<Usb> job){if(thread!=null&&!quit)jobs.Enqueue(job);}
    void Bench(int cmd){int t=(int)setTemp.Value,m=(int)mins.Value;Submit(u=>u.Bench(cmd,t,m));}
    void UI(Action a){try{if(!IsDisposed&&IsHandleCreated)BeginInvoke(a);}catch(InvalidOperationException){}}
    void Log(string s){
        string line=DateTime.Now.ToString("HH:mm:ss")+"  "+s;
        UI(delegate{
            if(events.Items.Count>=200)events.Items.RemoveAt(0);
            events.Items.Add(line);events.TopIndex=Math.Max(0,events.Items.Count-events.Height/events.ItemHeight);
        });
    }
    void Draw(Usb u){
        Heizung h=u.Model;
        int s=u.State,r=u.Reason;
        string status=Usb.Name(Usb.States,s);
        if(s==2||s==10){
            int sec=(int)Math.Max(0,Math.Ceiling((s==2?17:300)-(u.Now-u.Entered)));
            status=(s==2?"Busprüfung":"Sperrzeit")+string.Format(" · {0:00}:{1:00}",sec/60,sec%60);
        }
        string rx=u.Radio,ph=h.Phase,actual=h.Room.ToString("F1")+" °C",v=h.Volts.ToString("F2")+" V";
        bool fire=h.Flame,run=h.Running;
        string set=run?h.Target+" °C":"–";
        int remain=(int)Math.Max(0,Math.Ceiling(h.Until-u.Now));
        string time=string.Format("{0:00}:{1:00}",remain/60,remain%60);
        UI(delegate{
            Enable(true,s);phase.Text=ph;phase.ForeColor=run?hot:teal;temp.Text=actual;
            target.Text=set;volt.Text=v;flame.Text=fire?"An":"Aus";flame.ForeColor=fire?hot:muted;
            left.Text=time;state.Text=status;radio.Text=rx;
            reason.Text=r==0?"–":Usb.Name(Usb.Reasons,r);
            Text=title+"   |   "+ports.Text+"   |   "+ph+"   |   "+rx+"   |   "+set+"   "+time;
        });
    }
    void OpenPort(){
        if(ports.SelectedIndex<0){Log("Bitte einen COM-Port auswählen.");return;}
        string port=ports.Text;
        int room=(int)ambient.Value,problem=mode.SelectedIndex;
        double supply=(double)battery.Value;
        ports.Enabled=connect.Enabled=false;link.Text="Prüfe Kennung …";
        quit=false;jobs=new ConcurrentQueue<Action<Usb>>();
        thread=new Thread(new ThreadStart(delegate{
            string error="";
            try{
                using(Usb u=new Usb(Log)){
                    u.Model.Room=room;u.Model.Supply=supply;u.Model.Mode=problem;
                    u.Open(port);
                    UI(delegate{link.Text="●   T114 verbunden";connect.Text="Trennen";connect.Enabled=true;});
                    double last=-1;
                    while(!quit){
                        Action<Usb> job;
                        if(jobs.TryDequeue(out job))job(u);
                        u.Poll();if(u.Now-last>=.19){last=u.Now;Draw(u);}
                        Thread.Sleep(37);
                    }
                }
            }catch(Exception e){error=e.Message;}
            Log(error==""?"USB getrennt":error);
            UI(delegate{
                thread=null;Text=title;Enable(false,-1);
                foreach(Label l in new Label[]{phase,temp,volt,flame,left,target,state,radio,reason})l.Text="–";
                link.Text=error==""?"Getrennt":"Verbindung fehlt";
                ports.Enabled=connect.Enabled=true;connect.Text="Verbinden";
            });
        }));
        thread.IsBackground=true;thread.Start();
    }
    [STAThread] static int Main(string[] args){
        if(args.Length>0 && (args[0]=="--test"||args[0]=="--selftest"||args[0]=="--listen"||args[0]=="--faults"))return Tests.Run(args);
        Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
        if(args.Length==2&&args[0]=="--preview"){
            using(Simulator f=new Simulator(false)){
                f.Show();Application.DoEvents();
                using(Usb u=new Usb(f.Log)){u.State=0;u.Model.Tick(0);f.Draw(u);Application.DoEvents();}
                using(Bitmap b=new Bitmap(f.Width,f.Height)){f.DrawToBitmap(b,new Rectangle(0,0,f.Width,f.Height));b.Save(args[1],System.Drawing.Imaging.ImageFormat.Png);}
            }return 0;
        }
        Application.Run(new Simulator(args.Length==0));return 0;
    }
}
}

