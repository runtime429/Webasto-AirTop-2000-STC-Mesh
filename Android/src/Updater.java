package de.vito.fernwaerme;
public final class Updater extends no.nordicsemi.android.dfu.DfuBaseService {
    @Override protected Class<? extends android.app.Activity> getNotificationTarget(){ return Home.class; }
    // A bonded bootloader can reuse the application address. Ask Nordic's
    // best-effort refresh only on failed service lookup, before GATT closes.
    private boolean refreshOnClose;
    @Override protected void terminateConnection(android.bluetooth.BluetoothGatt gatt,int error){
        refreshOnClose=DfuStatus.serviceError(error);
        try{super.terminateConnection(gatt,error);}
        finally{refreshOnClose=false;}
    }
    @Override protected void refreshDeviceCache(android.bluetooth.BluetoothGatt gatt,boolean force){
        super.refreshDeviceCache(gatt,force||refreshOnClose);
    }
    @Override protected boolean isDebug(){return false;}
}
