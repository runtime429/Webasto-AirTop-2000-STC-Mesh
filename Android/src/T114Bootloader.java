package de.vito.fernwaerme;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.ParcelUuid;
import android.os.SystemClock;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

// Meshtastic bootloader 2.6.3 keeps the bonded peer's address on handoff.
// Require a fresh advertisement, never a cached BluetoothDevice name.
final class T114Bootloader {
    static final DfuChecklist checks=new DfuChecklist();
    enum Scan { FOUND, ABSENT, FAILED }
    static Scan find(BluetoothAdapter adapter,String address){
        BluetoothLeScanner scanner=adapter.getBluetoothLeScanner();
        if(scanner==null)return Scan.FAILED;
        ArrayBlockingQueue<Scan> result=new ArrayBlockingQueue<>(1);
        long since=SystemClock.elapsedRealtimeNanos();
        ScanCallback callback=new ScanCallback(){
            @Override public void onScanFailed(int code){result.offer(Scan.FAILED);}
            @Override public void onScanResult(int event,ScanResult r){
                ScanRecord ad=r.getScanRecord();
                if(ad==null)return;
                List<ParcelUuid> ids=ad.getServiceUuids();
                if(ids==null)return;
                try{
                    if(DfuChecklist.matches(address,r.getDevice().getAddress(),
                        r.getDevice().getBondState()==BluetoothDevice.BOND_BONDED,
                        since,r.getTimestampNanos(),ad.getDeviceName(),
                        ids.contains(new ParcelUuid(DfuChecklist.SERVICE)),
                        ids.contains(new ParcelUuid(UpdateFlow.SERVICE))))result.offer(Scan.FOUND);
                }catch(SecurityException denied){result.offer(Scan.FAILED);}
            }
        };
        ScanFilter match=new ScanFilter.Builder().setDeviceAddress(address).build();
        try{
            scanner.startScan(Collections.singletonList(match),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback);
            Scan status=result.poll(12,TimeUnit.SECONDS);
            return status==null?Scan.ABSENT:status;
        }catch(InterruptedException e){Thread.currentThread().interrupt();return Scan.FAILED;}
        catch(RuntimeException e){return Scan.FAILED;}
        finally{try{scanner.stopScan(callback);}catch(RuntimeException ignored){}}
    }
    static void application(BluetoothGatt g){
        BluetoothGattService s=g.getService(UpdateFlow.SERVICE);
        checks.application(s!=null,s!=null&&s.getCharacteristic(UpdateFlow.CONTROL)!=null);
    }
    static void inspect(BluetoothGatt g){
        BluetoothGattService s=g.getService(DfuChecklist.SERVICE);
        BluetoothGattCharacteristic c=s==null?null:s.getCharacteristic(DfuChecklist.CONTROL);
        checks.discovery(g.getService(UpdateFlow.SERVICE)!=null,s!=null,c!=null,
            c!=null&&c.getDescriptor(DfuChecklist.CCCD)!=null,
            s!=null&&s.getCharacteristic(DfuChecklist.DATA)!=null);
    }
}
