package de.vito.fernwaerme;
import android.bluetooth.*;
import android.content.Context;
import android.os.SystemClock;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

// Single worker serializes Android GATT operations. No OS autoConnect or background scanning.
final class BleLink extends BluetoothGattCallback implements Link {
    static final UUID SERVICE=UUID.fromString("6ba1b218-15a8-461f-9fa8-5dcae273eafd");
    static final UUID TX=UUID.fromString("f75c76d2-129e-4dad-a1dd-7866124401e7");
    static final UUID RX=UUID.fromString("2c55e69e-4993-11ed-b878-0242ac120002");
    static final UUID NUM=UUID.fromString("ed9da18c-a800-4f66-a670-aa7547e34453");
    static final UUID CCC=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static final int CONNECT=1,DISCOVER=2,MTU=3,SUBSCRIBE=4,SEND=5,READ=6,RSSI=7;
    private static class Event {
        final int type,status;final byte[] value;
        Event(int t,int s,byte[] v){type=t;status=s;value=v;}
    }
    private final BlockingQueue<Event> q=new LinkedBlockingQueue<>();
    private final AtomicBoolean more=new AtomicBoolean(true);
    private volatile boolean dead;
    private volatile int mtu=23,rssi;
    private long limit,nextRssi,lastRead;
    private BluetoothGatt g;
    private final byte[] ticket;
    private final BlockingQueue<byte[]> replies=new ArrayBlockingQueue<>(8);
    final ArrayBlockingQueue<byte[]> busPackets=new ArrayBlockingQueue<>(128);
    private void changed(BluetoothGattCharacteristic c,byte[] v){
        if(ticket==null){more.set(true);return;}
        if(c==rx&&(WBusCapture.matches(v)||WBusArchive.matches(v))){busPackets.offer(v.clone());return;}
        if(c==rx&&v!=null&&v.length>=28&&v.length<=91)replies.offer(v.clone());
    }
    byte[] directRead()throws IOException {
        if(dead||ticket==null)throw new IOException();
        try{return replies.poll(100,TimeUnit.MILLISECONDS);}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
    }
    private BluetoothGattCharacteristic tx,rx;
    private static long now(){return SystemClock.elapsedRealtime();}
    public void onConnectionStateChange(BluetoothGatt b,int s,int state){
        if(state==BluetoothProfile.STATE_CONNECTED&&s==0)q.offer(new Event(CONNECT,0,null));
        else if(s!=0||state==BluetoothProfile.STATE_DISCONNECTED){dead=true;q.offer(new Event(-1,s,null));}
    }
    public void onServicesDiscovered(BluetoothGatt b,int s){q.offer(new Event(DISCOVER,s,null));}
    public void onMtuChanged(BluetoothGatt b,int m,int s){mtu=m;q.offer(new Event(MTU,s,null));}
    public void onDescriptorWrite(BluetoothGatt b,BluetoothGattDescriptor d,int s){q.offer(new Event(SUBSCRIBE,s,null));}
    public void onCharacteristicWrite(BluetoothGatt b,BluetoothGattCharacteristic c,int s){q.offer(new Event(SEND,s,null));}
    public void onCharacteristicRead(BluetoothGatt b,BluetoothGattCharacteristic c,int s){
        byte[] v=c.getValue();q.offer(new Event(READ,s,v==null?new byte[0]:v.clone()));
    }
    public void onCharacteristicRead(BluetoothGatt b,BluetoothGattCharacteristic c,byte[] v,int s){q.offer(new Event(READ,s,v.clone()));}
    public void onCharacteristicChanged(BluetoothGatt b,BluetoothGattCharacteristic c){changed(c,c.getValue());}
    public void onCharacteristicChanged(BluetoothGatt b,BluetoothGattCharacteristic c,byte[] v){changed(c,v);}
    public void onReadRemoteRssi(BluetoothGatt b,int r,int s){rssi=s==0?r:0;q.offer(new Event(RSSI,0,null));}
    private byte[] await(boolean ok,int type,int ms)throws IOException{
        long end=Math.min(limit,now()+ms);
        try{
            while(ok&&!dead&&now()<end){
                Event e=q.poll(Math.max(1,end-now()),TimeUnit.MILLISECONDS);
                if(e==null||dead)break;
                if(e.type==MTU&&type!=MTU)continue;
                if(e.type!=type||e.status!=0)break;
                return e.value;
            }
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}
        throw new IOException("GATT "+type);
    }
    BleLink(Context c,BluetoothDevice peer,long deadline)throws IOException{this(c,peer,deadline,null);}
    BleLink(Context c,BluetoothDevice peer,long deadline,byte[] proof)throws IOException{
        ticket=proof==null?null:proof.clone();
        if(peer.getBondState()!=BluetoothDevice.BOND_BONDED)throw new IOException();
        limit=deadline;
        try{
            g=peer.connectGatt(c,false,this,BluetoothDevice.TRANSPORT_LE);
            await(g!=null,CONNECT,5500);
            await(g.requestMtu(247),MTU,3500);
            if(mtu<115)throw new IOException("MTU");
            await(g.discoverServices(),DISCOVER,4500);
            if(ticket!=null)T114Bootloader.application(g);
            BluetoothGattService svc=g.getService(ticket==null?SERVICE:UpdateFlow.SERVICE);
            if(svc==null)throw new IOException();
            tx=svc.getCharacteristic(ticket==null?TX:UUID.fromString("197a4472-6e9a-471d-81ab-0f50fd268a20"));
            rx=svc.getCharacteristic(ticket==null?RX:UUID.fromString("197a4473-6e9a-471d-81ab-0f50fd268a20"));
            BluetoothGattCharacteristic count=ticket==null?svc.getCharacteristic(NUM):rx;
            if(tx==null||rx==null||count==null||!g.setCharacteristicNotification(count,true))throw new IOException();
            BluetoothGattDescriptor desc=count.getDescriptor(CCC);
            if(desc==null)throw new IOException();
            desc.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            await(g.writeDescriptor(desc),SUBSCRIBE,4500);
            limit=Long.MAX_VALUE;
        }catch(IOException|RuntimeException e){close();throw e;}
    }
    String ota() throws IOException{
        BluetoothGattService svc=g.getService(UpdateFlow.SERVICE);
        BluetoothGattCharacteristic auth=svc==null?null:svc.getCharacteristic(UpdateFlow.CONTROL);
        if(auth==null)throw new IOException("XIAO benötigt R8 per USB");
        String address=g.getDevice().getAddress();
        auth.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        auth.setValue("W8!XXIAO-R8-DFU!".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        await(g.writeCharacteristic(auth),SEND,4000);
        return address;
    }
    public void send(byte[] b)throws IOException{
        if(ticket!=null){
            if(b.length!=28||ticket.length!=12)throw new IOException();
            byte[] data=new byte[40];System.arraycopy(ticket,0,data,0,12);System.arraycopy(b,0,data,12,28);b=data;
        }
        if(dead||b.length>mtu-3)throw new IOException();
        tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        tx.setValue(b);
        await(g.writeCharacteristic(tx),SEND,3500);more.set(true);
    }
    public int read(byte[] b)throws IOException{
        if(dead)throw new IOException();
        if(now()>=nextRssi){nextRssi=now()+12000;if(g.readRemoteRssi())await(true,RSSI,2500);}
        if(!more.getAndSet(false)&&now()-lastRead<2000){
            SystemClock.sleep(90);return 0;
        }
        byte[] v=await(g.readCharacteristic(rx),READ,3500);
        lastRead=now();
        if(v==null||v.length==0)return 0;
        if(v.length>512||v.length+4>b.length)throw new IOException();
        more.set(true);
        b[0]=(byte)148;b[1]=(byte)195;b[2]=(byte)(v.length>>8);b[3]=(byte)v.length;
        System.arraycopy(v,0,b,4,v.length);
        return v.length+4;
    }
    public int signal(){return rssi;}
    public void close(){
        if(ticket!=null)java.util.Arrays.fill(ticket,(byte)0);replies.clear();
        dead=true;
        if(g!=null){try{g.disconnect();}catch(RuntimeException ignored){}
            try{g.close();}catch(RuntimeException ignored){}g=null;}
    }
}
