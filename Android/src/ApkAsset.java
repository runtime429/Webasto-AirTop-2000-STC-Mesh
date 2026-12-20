package de.vito.fernwaerme;
import java.io.IOException;
import java.security.*;

final class ApkAsset {
    static final String REPO="runtime429/Webasto-AirTop-2000-STC-Mesh";
    static final String PREFIX="https://github.com/"+REPO+"/releases/download/";
    final String name,url,hash;
    final int size;
    final long version;
    private ApkAsset(String name,String url,String hash,int size){
        this.name=name;this.url=url;this.hash=hash;this.size=size;version=ApkVersion.asset(name);
    }
    static ApkAsset choose(ApkAsset current,boolean draft,boolean prerelease,String tag,
                           String state,String name,String link,String digest,long size){
        if(draft||prerelease||!"uploaded".equals(state)||size<1||size>16*1024*1024||
           !tag.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*")||name.contains("/")||
           !link.equals(PREFIX+tag+"/"+name)||!digest.matches("sha256:[a-f0-9]{64}")||
           ApkVersion.asset(name)<=(current==null?-1:current.version))return current;
        return new ApkAsset(name,link,digest.substring(7),(int)size);
    }
    boolean newer(String installed){
        long v=ApkVersion.installed(installed);
        return v>=0 && version>v;
    }
    void check(byte[] apk)throws GeneralSecurityException,IOException{
        if(apk.length!=size)throw new IOException();
        byte[] expected=new byte[32];
        for(int i=0;i<32;i++)expected[i]=(byte)Integer.parseInt(hash.substring(i*2,i*2+2),16);
        if(!MessageDigest.isEqual(expected,MessageDigest.getInstance("SHA-256").digest(apk)))throw new IOException();
    }
}
