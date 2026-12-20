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
    static final long WINDOW=21600000L;
    private static final String ALIAS="airtop.direct.1";
    final Wire.Result ticket;
    final long end;
    DirectLease(Wire.Result r,long until){ticket=r;end=until;}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(ALIAS,0);}
    private static int boot(Context c)throws Exception{
        return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT);
    }
    static void remove(Context c){prefs(c).edit().clear().apply();}
    static boolean present(Context c){
        if(!prefs(c).contains("data"))return false;
        long remaining=prefs(c).getLong("end",0)-SystemClock.elapsedRealtime();
        if(remaining>0&&remaining<=WINDOW)return true;
        remove(c);return false;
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
    static boolean store(Context c,Wire.Result r,long until){
        byte[] raw=new byte[41];
        try{
            ByteBuffer.wrap(raw).putInt(boot(c)).putLong(until).put(r.address.getBytes(StandardCharsets.US_ASCII)).put(r.proof);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key(true));
            byte[] iv=cipher.getIV(),body=cipher.doFinal(raw);
            if(iv.length!=12)return false;
            byte[] file=ByteBuffer.allocate(12+body.length).put(iv).put(body).array();
            prefs(c).edit().putString("data",Base64.encodeToString(file,Base64.NO_WRAP)).putLong("end",until).apply();
            return true;
        }catch(Exception e){remove(c);return false;}
        finally{Arrays.fill(raw,(byte)0);}
    }
    static DirectLease restore(Context c){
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
