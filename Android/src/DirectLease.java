package de.vito.fernwaerme;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

// Only a validated short-lived BLE capability survives process death.
// Never persist the pairing PIN, measurements or outgoing commands.
final class DirectLease {
    static final long WINDOW=ReceiverAccess.WINDOW;
    private static final ReceiverAccess memory=new ReceiverAccess();
    private static final String ALIAS="airtop.direct.1";
    final Wire.Result ticket;
    final long end;
    DirectLease(Wire.Result r,long until){ticket=r;end=until;}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(ALIAS,0);}
    private static int boot(Context c)throws Exception{
        return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT);
    }
    static synchronized void remove(Context c){memory.clear();prefs(c).edit().clear().apply();}
    static void preferDirect(Context c,boolean on){prefs(c).edit().putBoolean("useDirect",on).apply();}
    static synchronized boolean preferred(Context c){
        long end=memory.expires();
        if(end==0)end=prefs(c).getLong("end",0);
        return ReceiverAccess.resume(prefs(c).getBoolean("useDirect",false),end,SystemClock.elapsedRealtime());
    }
    static synchronized long minutes(Context c){
        long now=SystemClock.elapsedRealtime();
        long end=memory.expires();
        if(end==0&&prefs(c).contains("data"))end=prefs(c).getLong("end",0);
        long left=ReceiverAccess.remaining(end,now);
        if(left==0&&end!=0)remove(c);
        return (left+59999)/60000;
    }
    static boolean present(Context c){
        return minutes(c)>0;
    }
    private static SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException();
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    static synchronized boolean store(Context c,Wire.Result r,long until){
        memory.remember(r,until);
        byte[] raw=new byte[41];
        try{
            ByteBuffer.wrap(raw).putInt(boot(c)).putLong(until).put(r.address.getBytes(StandardCharsets.US_ASCII)).put(r.proof);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key(true));
            byte[] iv=cipher.getIV(),body=cipher.doFinal(raw);
            if(iv.length!=12)throw new IllegalStateException();
            byte[] file=ByteBuffer.allocate(12+body.length).put(iv).put(body).array();
            prefs(c).edit().putString("data",Base64.encodeToString(file,Base64.NO_WRAP)).putLong("end",until).apply();
            return true;
        }catch(Exception e){prefs(c).edit().remove("data").remove("end").apply();return false;}
        finally{Arrays.fill(raw,(byte)0);}
    }
    static synchronized DirectLease restore(Context c){
        Wire.Result live=memory.get(SystemClock.elapsedRealtime());
        if(live!=null)return new DirectLease(live,memory.expires());
        if(!present(c))return null;
        byte[] raw=null;
        try{
            byte[] data=Base64.decode(prefs(c).getString("data",""),Base64.NO_WRAP);
            if(data.length!=69)throw new IllegalStateException();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,data,0,12));
            raw=cipher.doFinal(data,12,data.length-12);
            ByteBuffer b=ByteBuffer.wrap(raw);
            if(b.getInt()!=boot(c))throw new IllegalStateException();
            long until=b.getLong(),left=until-SystemClock.elapsedRealtime();
            if(left<=0||left>WINDOW)throw new IllegalStateException();
            Wire.Result t=new Wire.Result(1,24,40,0,0);
            t.address=new String(raw,12,17,StandardCharsets.US_ASCII);
            t.proof=Arrays.copyOfRange(raw,29,41);
            return new DirectLease(t,until);
        }catch(Exception ex){remove(c);return null;}
        finally{if(raw!=null)Arrays.fill(raw,(byte)0);}
    }
}
