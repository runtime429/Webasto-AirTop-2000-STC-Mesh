package de.vito.fernwaerme;
import java.io.ByteArrayOutputStream;
import java.nio.*;
import java.util.Arrays;
import java.security.SecureRandom;

// Subset of Meshtastic 2.7.26 mesh.proto used by the paired USB client.
final class Wire {
    static final int START=1, STOP=2, STATUS=3, SAMPLE=4, ADJUST=5, INFO=6, UPDATE=8, BT_ON=9, BT_OFF=10, HOURS=11, ERRORS=12, RECORD_ON=13, RECORD_OFF=14;
    static final SecureRandom rng=new SecureRandom();
    static int id(){int n;do{n=rng.nextInt();}while(n==0);return n;}
    static class PB extends ByteArrayOutputStream {
        PB var(int v){while((v&~127)!=0){write(v|128);v>>>=7;}write(v);return this;}
        PB u(int k,int v){return var(k*8).var(v);}
        PB fix(int k,int v){var(k*8+5);for(int i=0;i<4;i++)write(v>>>(8*i));return this;}
        PB b(int k,byte[] v){var(k*8+2).var(v.length);write(v,0,v.length);return this;}
    }
    static int var(ByteBuffer b){
        int n=0;
        for(int i=0;i<64;i+=7){int c=b.get()&255;if(i<32)n|=(c&127)<<i;if(c<128)return n;}
        throw new IllegalArgumentException();
    }
    static class Fields {
        final int[] n=new int[32]; final byte[][] bytes=new byte[32][];
        Fields(byte[] data){
            if(data==null)throw new IllegalArgumentException();
            ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            while(b.hasRemaining()){
                int tag=var(b),k=tag>>>3;
                if(k==0)throw new IllegalArgumentException();
                if(k>=32)k=0;
                switch(tag&7){
                    case 0:n[k]=var(b);break;
                    case 1:b.getLong();break;
                    case 2:int s=var(b);if(s<0||s>b.remaining())throw new IllegalArgumentException();
                        bytes[k]=new byte[s];b.get(bytes[k]);break;
                    case 5:n[k]=b.getInt();break;
                    default:throw new IllegalArgumentException();
                }
            }
        }
    }
    static final class Route {
    final int XIAO,T114;
    private final byte[] KEY;
    Route(byte[] local,int sender){
        if(!Local.response(local)||local.length!=104||sender==0||sender==-1)throw new IllegalArgumentException();
        ByteBuffer b=ByteBuffer.wrap(local).order(ByteOrder.LITTLE_ENDIAN);
        XIAO=b.getInt(64);T114=b.getInt(68);
        KEY=Arrays.copyOfRange(local,72,104);
        if(sender!=XIAO||XIAO==T114||T114==-1||T114==0||Arrays.equals(KEY,new byte[32]))throw new IllegalArgumentException();
    }
    byte[] toRadio(byte[] payload){
        byte[] d=new PB().u(1,256).b(2,payload).toByteArray();
        byte[] packet=new PB().fix(2,T114).b(4,d).fix(6,id()).u(9,3).u(10,1).u(11,70)
            .b(16,KEY).u(17,1).toByteArray();
        return new PB().b(1,packet).toByteArray();
    }
    byte[] fromRadio(Fields f){
        Fields p=new Fields(f.bytes[2]);
        if(p.n[1]!=T114||p.n[2]!=XIAO||p.n[14]!=0||p.n[17]!=1||!Arrays.equals(KEY,p.bytes[16]))return null;
        Fields d=new Fields(p.bytes[4]);
        return d.n[1]==256?d.bytes[2]:null;
    }
    }
    static class Decoder {
        int pos,size; final byte[] buf=new byte[512];
        byte[] push(int c){
            c&=255;
            if(pos==0){if(c==148)pos=1;}
            else if(pos==1)pos=c==195?2:c==148?1:0;
            else if(pos==2){size=c<<8;pos++;}
            else if(pos==3){size+=c;pos=size<1||size>512?0:4;}
            else {buf[pos++-4]=(byte)c;if(pos==size+4){pos=0;return Arrays.copyOf(buf,size);}}
            return null;
        }
    }
    static final class Job {
        final int command,nonce=id(),temp,minutes;
        byte[] token=new byte[12];
        int phase=1;
        long deadline,sendAfter;
        final boolean withVersion;
        Job(int cmd,int t,int m,long now){
            this(cmd,t,m,now,false);
        }
        Job(int cmd,int t,int m,long now,boolean version){
            if(cmd<1||cmd==7||cmd>RECORD_OFF||t<5||t>35||m<5||m>120)throw new IllegalArgumentException();
            boolean heat=cmd==START||cmd==ADJUST;
            command=cmd;temp=heat?t:24;minutes=heat?m:40;deadline=now+18000;
            withVersion=cmd==INFO||(version&&read());
            if(read()){
                rng.nextBytes(token);
                token[0]='R';token[1]='5';token[2]=(byte)(withVersion?1:0);
                if(cmd==SAMPLE){token[6]='P';token[7]='1';token[8]='6';}
                if(cmd==SAMPLE||diagnostic())deadline=now+40000;
            }
        }
        private boolean extendedDiagnostic,combined;
        void diagnostic17(boolean both,long now){
            if(!diagnostic()||phase!=1||(both&&command!=HOURS))throw new IllegalArgumentException();
            extendedDiagnostic=true;combined=both;deadline=now+55000;
            token[3]='D';token[4]='1';token[5]='7';token[6]=(byte)(both?1:0);
        }
        boolean diagnostic(){return command==HOURS||command==ERRORS;}
        boolean read(){return diagnostic()||command==SAMPLE||command==STATUS||command==INFO;}
        boolean recorder(){return command==RECORD_ON||command==RECORD_OFF;}
        private boolean statusRequested;
        byte[] radioFrame(long utcMillis){
            if(phase==1&&read()&&!diagnostic()){
                statusRequested=true;
                token[3]='R';token[4]='1';token[5]='3';
            }
            byte[] data=frame();
            if(command==RECORD_ON&&phase==3){
                if(utcMillis<1577836800000L||utcMillis>=4102444800000L)throw new IllegalArgumentException();
                ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(24,(int)(utcMillis/1000));
            }
            return data;
        }
        byte[] frame(){
            return ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).put((byte)87).put((byte)2)
                .put((byte)phase).put((byte)command).putInt(nonce).put(token).put((byte)0)
                .put((byte)temp).put((byte)minutes).array();
        }
        boolean confirm(long now){
            if(phase!=2||now<sendAfter||now>=deadline)return false;
            phase=3;deadline=now+(command==SAMPLE?40000:read()?21000:49000);return true;
        }
        Result receive(byte[] p,long now){
            // Exact length is checked below for each phase and command.
            if(p==null||now>=deadline||p.length<28||p.length>95)return null;
            ByteBuffer b=ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN);
            if(b.get()!=87||b.get()!=2)return null;
            int incoming=b.get()&255;
            boolean direct=phase==1&&read()&&incoming==4;
            if((!direct&&incoming!=phase+1)||b.get()!=command||b.getInt()!=nonce)return null;
            byte[] tok=new byte[12];b.get(tok);
            int code=b.get()&255,t=b.get()&255,m=b.get()&255,reason=b.get()&255,remaining=b.getInt();
            if(t<5||t>35||m<5||m>120||code>8||remaining<0||remaining>7200||reason>5)return null;
            if((!read()||(phase==1&&!direct))&&(temp!=t||minutes!=m||reason!=0))return null;
            if(phase==1&&!direct){
                if(p.length!=28||Arrays.equals(tok,new byte[12])||code!=0||remaining!=0)return null;
                if(read()&&Arrays.equals(tok,token))return null;
                token=tok;phase=2;sendAfter=now+2000;return null;
            }
            if(diagnostic()){
                if(!direct||!Arrays.equals(tok,token)||p.length<32||(code!=6&&remaining!=0))return null;
                Result diag=new Result(code,t,m,reason,remaining);
                if(extendedDiagnostic&&code==0&&p.length==32&&p[28]==17&&p[31]==0){
                    diag.waitStage=p[29]&255;diag.waitSeconds=p[30]&255;
                    if(diag.waitStage<1||diag.waitStage>3||diag.waitSeconds>(diag.waitStage==2?17:20))return null;
                    return diag; // Informational only. Keep waiting on the original deadline.
                }
                if(code<3||code==4)return null;
                if(combined&&code==5&&p.length>=37&&(p.length&1)==1){
                    diag.diagnostic=Arrays.copyOfRange(p,28,36);
                    diag.extraFaults=Arrays.copyOfRange(p,36,p.length);
                    if(!Diagnostics.valid(HOURS,diag.diagnostic)||!Diagnostics.valid(ERRORS,diag.extraFaults))return null;
                }else if(p.length==32){
                    diag.readError=p[29]&255;
                    if(diag.readError<0x81||diag.readError>0x8e)return null;
                }else{
                    diag.diagnostic=Arrays.copyOfRange(p,32,p.length);
                    if(!Diagnostics.valid(command,diag.diagnostic))return null;
                }
                phase=4;return diag;
            }
            if(command==UPDATE||command==BT_ON){
                if(phase!=3||!Arrays.equals(tok,token)||remaining!=0)return null;
                if(code==3 && p.length==28){phase=4;return new Result(3,t,m,0,0);}
                if(code!=1||p.length!=40)return null;
                String pin=new String(p,28,6,java.nio.charset.StandardCharsets.US_ASCII);
                String address=Local.addr(p,34);
                if(!pin.matches("[1-9][0-9]{5}")||address.equals("00:00:00:00:00:00"))return null;
                Result ticket=new Result(1,t,m,0,0);
                ticket.pin=pin;ticket.address=address;ticket.proof=tok;phase=4;return ticket;
            }
            boolean version=command==INFO||(direct&&withVersion);
            int size=version?56:read()?32:28;
            boolean power=direct&&command==SAMPLE&&token[6]=='P'&&token[7]=='1'&&token[8]=='6'
                &&p.length==size+(statusRequested?3:2);
            boolean extended=direct&&statusRequested&&p.length==size+(power?3:1);
            if((!direct&&phase!=3)||!Arrays.equals(tok,token)||code==0||(!extended&&!power&&p.length!=size))return null;
            if(extended&&(p[size]&255)>3)return null;
            if(recorder()&&(remaining!=0||(code!=3&&code!=4&&code!=(command==RECORD_ON?1:2))))return null;
            if(direct&&(code==1||code==2||code==4||(code!=6&&remaining!=0)))return null;
            Result r=new Result(code,t,m,reason,remaining);
            if(extended)r.recorderState=p[size]&255;
            if(version)r.firmware=Local.version(extended||power?Arrays.copyOf(p,size):p,32);
            if(command==SAMPLE && (code==6 || (code==5&&remaining==0))){
                int raw=b.get()&255,fl=b.get()&255,mv=b.getShort()&65535;
                if(raw>=10&&raw<=135&&mv>=6000&&mv<=18000){r.temp=raw-50;r.mv=mv;r.flame=fl<=1?fl:-1;}
                else if(raw==255 && mv==0 && fl>=0x81 && fl<=0x8e)r.readError=fl;
            }
            if(power){
                if(r.mv==0)return null;
                int watts=b.getShort(p.length-2)&65535;
                if(watts!=65535)r.watts=watts;
            }
            phase=4;return r;
        }
    }
    static class Result {
        final int code,target,duration,reason,left;
        int temp,mv,watts=-1,flame=-1,readError,recorderState=-1;
        int waitStage,waitSeconds;
        String firmware,pin,address;byte[] proof,diagnostic,extraFaults;
        Result(int c,int t,int d,int r,int l){code=c;target=t;duration=d;reason=r;left=l;}
        boolean active(){return code==6||code==1;}
    }
}
