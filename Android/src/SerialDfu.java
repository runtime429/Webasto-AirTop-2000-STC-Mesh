package de.vito.fernwaerme;

import java.io.*;
import java.nio.*;
import java.util.zip.*;

// nRF52 legacy serial DFU. Only application images from a verified UpdateBundle.
final class SerialDfu {
    interface Port {
        void write(byte[] packet)throws IOException;
        int read(byte[] b)throws IOException;
        void pause(int millis)throws InterruptedException;
        void status(String text,int percent);
    }
    static int model(int vid,int pid,String product){
        if(vid==0x239a&&pid==0x0071&&"HT-n5262".equals(product))return 2;
        if(vid==0x2886&&pid==0x0045&&"XIAO nRF52840 Sense".equals(product))return 1;
        return 0;
    }
    private final byte[] bin,init;
    private int sequence;
    SerialDfu(UpdateBundle bundle,boolean receiver)throws IOException{
        byte[] binary=null,meta=null;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bundle.image(receiver)))){
            ZipEntry e;
            while((e=zip.getNextEntry())!=null){
                String name=e.getName();
                if(name.endsWith(".bin"))binary=entry(zip,0xed000-(receiver?0x26000:0x27000));
                else if(name.endsWith(".dat"))meta=entry(zip,14);
                else entry(zip,4096);
            }
        }
        bin=binary;init=meta;
        UpdateBundle.check(bin!=null&&init!=null&&init.length==14&&bin.length>100000&&bin.length%4==0);
        ByteBuffer dat=ByteBuffer.wrap(init).order(ByteOrder.LITTLE_ENDIAN);
        UpdateBundle.check(dat.getShort(8)==1&&dat.getShort(10)==(receiver?0xb6:0x123)&&
                           (dat.getShort(12)&65535)==crc(bin,bin.length));
        int base=receiver?0x26000:0x27000;
        ByteBuffer vector=ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN);
        int stack=vector.getInt(),entry=vector.getInt();
        UpdateBundle.check(stack>0x20000000&&stack<=0x20040000&&(entry&1)!=0&&entry>=base&&entry<base+bin.length);
    }
    private static byte[] entry(InputStream in,int max)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        byte[] b=new byte[4096];int n;
        while((n=in.read(b))!=-1){UpdateBundle.check(data.size()+n<=max);data.write(b,0,n);}
        return data.toByteArray();
    }
    private static int crc(byte[] data,int len){
        int c=65535;
        for(int i=0;i<len;i++){
            c^=(data[i]&255)<<8;
            for(int bit=0;bit<8;bit++)c=((c<<1)^((c&32768)!=0?0x1021:0))&65535;
        }
        return c;
    }
    static byte[] packet(int seq,int type,byte[] payload,int offset,int size){
        int length=size+4;
        byte[] a=new byte[length+6];
        a[0]=(byte)(0xc0|seq|(((seq+1)&7)<<3));
        a[1]=(byte)(14|(length<<4));a[2]=(byte)(length>>>4);
        a[3]=(byte)-(a[0]+a[1]+a[2]);a[4]=(byte)type;
        System.arraycopy(payload,offset,a,8,size);
        int sum=crc(a,a.length-2);a[a.length-2]=(byte)sum;a[a.length-1]=(byte)(sum>>>8);
        ByteArrayOutputStream out=new ByteArrayOutputStream(a.length+16);
        out.write(192);
        for(byte b:a){
            if((b&255)==192){out.write(219);out.write(220);}
            else if((b&255)==219){out.write(219);out.write(221);}
            else out.write(b);
        }
        out.write(192);return out.toByteArray();
    }
    private void send(Port port,int command,byte[] data,int off,int n)throws IOException{
        sequence=(sequence+1)&7;
        port.write(packet(sequence,command,data,off,n));
        // A standalone ACK is always a four-byte header between two SLIP delimiters.
        int wanted=((sequence+1)&7)<<3;
        byte[] response=new byte[64];int position=0;
        long deadline=System.nanoTime()+4000000000L;
        while(System.nanoTime()<deadline){
            int count=port.read(response);
            for(int i=0;i<count;i++){
                int b=response[i]&255;
                if(position==0&&b!=192)continue;
                if(position==1&&b==192)continue;
                int expected=position==0||position==5?192:position==1?wanted:position==4?(-wanted&255):0;
                if(b!=expected)throw new IOException("USB-Bestätigung ungültig");
                if(++position==6)return;
            }
        }
        throw new IOException("USB-Bestätigung fehlt");
    }
    void install(Port port)throws IOException,InterruptedException{
        if(sequence!=0)throw new IOException();
        port.status("Anwendungsspeicher wird vorbereitet",0);
        byte[] app=ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).putInt(4).putInt(0).putInt(0).putInt(bin.length).array();
        send(port,3,app,0,app.length);
        port.pause((bin.length/4096+1)*90);
        send(port,1,java.util.Arrays.copyOf(init,16),0,16);
        int last=0;
        for(int p=0;p<bin.length;p+=512){
            int n=Math.min(512,bin.length-p);
            send(port,4,bin,p,n);
            if((p+n)%4096==0||p+n==bin.length)port.pause(110);
            int next=99*(p+n)/bin.length;
            if(next!=last){last=next;port.status("USB-Übertragung",next);}
        }
        port.status("Bootloader prüft Firmware",99);
        send(port,5,new byte[0],0,0);
    }
}
