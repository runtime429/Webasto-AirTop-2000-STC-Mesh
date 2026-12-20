package de.vito.fernwaerme;
public final class Updater extends no.nordicsemi.android.dfu.DfuBaseService {
    @Override protected Class<? extends android.app.Activity> getNotificationTarget(){ return Home.class; }
    @Override protected boolean isDebug(){return false;}
}
