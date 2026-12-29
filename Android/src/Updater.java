package de.vito.fernwaerme;
public final class Updater extends no.nordicsemi.android.dfu.DfuBaseService {
    @Override protected Class<? extends android.app.Activity> getNotificationTarget(){ return Home.class; }
    // A bonded bootloader can reuse the application address. Ask Nordic's
    // best-effort refresh only on failed service lookup, before GATT closes.
    private boolean refreshOnClose;
    @Override protected android.bluetooth.BluetoothGatt connect(String address){
        android.bluetooth.BluetoothGatt gatt=super.connect(address);
        if(gatt!=null&&mConnectionState==STATE_CONNECTED_AND_READY&&UpdateFlow.receiverDfu())
            T114Bootloader.inspect(gatt);
        return gatt;
    }
    @Override protected void terminateConnection(android.bluetooth.BluetoothGatt gatt,int error){
        refreshOnClose=DfuStatus.serviceError(error);
        try{
            // Some Android stacks keep the bonded application table until refresh
            // is requested while still connected. Nordic also refreshes on close.
            if(error==ERROR_SERVICE_NOT_FOUND&&UpdateFlow.receiverDfu()&&
               mConnectionState==STATE_CONNECTED_AND_READY)super.refreshDeviceCache(gatt,true);
            super.terminateConnection(gatt,error);
        }
        finally{refreshOnClose=false;}
    }
    @Override protected void refreshDeviceCache(android.bluetooth.BluetoothGatt gatt,boolean force){
        super.refreshDeviceCache(gatt,force||refreshOnClose);
    }
    @Override protected boolean isDebug(){return false;}
}
