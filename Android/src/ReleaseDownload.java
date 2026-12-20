package de.vito.fernwaerme;

import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

final class ReleaseDownload {
    static final String SOURCE="https://github.com/runtime429/Webasto-AirTop-2000-STC-Mesh/releases/latest/download/w447.ota";
    static final class Missing extends IOException {}
    static boolean allowed(URL url){
        String host=url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null &&
            (url.getPort()==-1||url.getPort()==443) &&
            ("github.com".equals(host)||"release-assets.githubusercontent.com".equals(host)||
             "objects.githubusercontent.com".equals(host));
    }
    static byte[] fetch() throws IOException {
        return fetch(SOURCE,UpdateBundle.LIMIT);
    }
    static byte[] fetch(String source,int limit) throws IOException {
        URL url=new URL(source);
        for(int i=0;i<5 && allowed(url);i++){
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            try{
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(12000);
                c.setReadTimeout(20000);
                c.setUseCaches(false);
                c.setRequestProperty("Accept-Encoding","identity");
                int code=c.getResponseCode();
                if(code==404)throw new Missing();
                if(code==301||code==302||code==303||code==307||code==308){
                    String next=c.getHeaderField("Location");
                    if(next==null)throw new IOException();
                    url=new URL(url,next);
                    continue;
                }
                if(code!=200||c.getContentLengthLong()>limit)throw new IOException();
                return UpdateBundle.read(c.getInputStream(),limit);
            }finally{c.disconnect();}
        }
        throw new IOException("Unzulässige Weiterleitung");
    }
}
