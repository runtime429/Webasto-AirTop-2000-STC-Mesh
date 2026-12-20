package de.vito.fernwaerme;
import android.hardware.usb.*;
import java.io.IOException;

final class Cdc implements Link {
    private UsbDeviceConnection conn;
    private UsbEndpoint in,out;
    private UsbInterface ctl,data;
    static boolean candidate(UsbDevice d){
        if(!((d.getVendorId()==0x239a&&d.getProductId()==0x810b)||
            (d.getVendorId()==0x2886&&d.getProductId()==0x0166)))return false;
        for(int i=0;i<d.getInterfaceCount();i++)if(d.getInterface(i).getInterfaceClass()==10)return true;
        return false;
    }
    Cdc(UsbManager manager,UsbDevice d)throws IOException{
        for(int i=0;i<d.getInterfaceCount();i++){
            UsbInterface f=d.getInterface(i);
            if(f.getInterfaceClass()==2)ctl=f;
            if(f.getInterfaceClass()==10)data=f;
        }
        if(ctl==null||data==null)throw new IOException();
        for(int i=0;i<data.getEndpointCount();i++){
            UsbEndpoint ep=data.getEndpoint(i);
            if(ep.getType()!=2)continue;
            if(ep.getDirection()==128)in=ep;else out=ep;
        }
        conn=manager.openDevice(d);
        if(conn==null)throw new IOException();
        try {
            if(in==null||out==null||!conn.claimInterface(ctl,true)||!conn.claimInterface(data,true))throw new IOException();
            byte[] line={0,(byte)194,1,0,0,0,8};
            if(conn.controlTransfer(33,32,0,ctl.getId(),line,7,1000)<0||
                conn.controlTransfer(33,34,3,ctl.getId(),null,0,1000)<0)throw new IOException();
        }catch(IOException|RuntimeException e){close();throw e;}
    }
    public void send(byte[] b)throws IOException{
        byte[] a=new byte[b.length+4];a[0]=(byte)148;a[1]=(byte)195;
        a[2]=(byte)(b.length>>8);a[3]=(byte)b.length;System.arraycopy(b,0,a,4,b.length);
        if(conn.bulkTransfer(out,a,a.length,1200)!=a.length)throw new IOException();
    }
    public int read(byte[] b){return conn.bulkTransfer(in,b,b.length,180);}
    public void close(){if(conn!=null){
        try{send(Local.message(Local.RELEASE));}catch(Exception ignored){}
        try{conn.controlTransfer(33,34,0,ctl.getId(),null,0,300);}catch(Exception ignored){}
        conn.close();
    }}
}
