package de.vito.fernwaerme;
import java.io.*;
import java.util.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.zip.*;

// Both targets and the version are covered by the same signature.
final class UpdateBundle {
    final int revision;
    private final byte[] t114,xiao;
    static final int LIMIT=1900000;
    static byte[] read(InputStream is,int limit)throws IOException {
        if(is==null)throw new IOException("Datei nicht verfügbar");
        try(InputStream in=is;ByteArrayOutputStream o=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];
            int len;
            while((len=in.read(buf))!=-1){
                if(len>limit-o.size())throw new IOException("Datei zu groß");
                o.write(buf,0,len);
            }
            return o.toByteArray();
        }
    }
    static int revision(String v){
        if(v==null||!v.matches("R[1-9][0-9]{0,5}-[0-9A-Za-z._+-]+"))return -1;
        return Integer.parseInt(v.substring(1,v.indexOf('-')));
    }
    static void check(boolean ok)throws IOException {
        if(!ok)throw new IOException("Paket ungültig oder nicht für diesen W447 freigegeben");
    }
    UpdateBundle(byte[] file,byte[] der,int floor)throws Exception {
        check(file.length>100&&file.length<=LIMIT);
        ByteBuffer b=ByteBuffer.wrap(file);
        check(b.getLong()==0x573434374f544131L);
        revision=b.getInt();int t=b.getInt(),x=b.getInt();
        check(t>100000&&x>100000&&t<=850000&&x<=850000&&revision>=floor&&revision<=999999);
        int signed=20+t+x;
        check(file.length>signed&&file.length<=signed+72);
        Signature s=Signature.getInstance("SHA256withECDSA");
        s.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der)));
        s.update(file,0,signed);
        check(s.verify(file,signed,file.length-signed));
        t114=Arrays.copyOfRange(file,20,20+t);
        xiao=Arrays.copyOfRange(file,20+t,signed);
        validate(t114,true);validate(xiao,false);
    }
    private static void validate(byte[] z,boolean receiver)throws IOException{
        String expected=receiver?"firmware-heltec-mesh-node-t114-":"firmware-seeed_xiao_nrf52840_kit-";
        Set<String> types=new HashSet<>();
        try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(z))){
            ZipEntry e;
            while((e=in.getNextEntry())!=null){
                String name=e.getName();
                if(name.equals("manifest.json")){check(types.add("manifest"));continue;}
                check(name.startsWith(expected)&&name.matches("[a-zA-Z0-9._-]+\\.(bin|dat)"));
                check(types.add(name.substring(name.length()-3)));
            }
        }
        check(types.size()==3);
    }
    byte[] image(boolean receiver){return (receiver?t114:xiao).clone();}
}
