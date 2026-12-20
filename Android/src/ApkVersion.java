package de.vito.fernwaerme;
import java.util.regex.*;

final class ApkVersion {
    private static final String VERSION="([0-9]{1,4})\\.([0-9]{1,4})(?:\\.([0-9]{1,4}))?";
    static long installed(String version){return rank(version,VERSION+"(?:-[A-Za-z0-9.-]+)?");}
    static long asset(String path){
        if(path==null)return -1;
        return rank(path.substring(path.lastIndexOf('/')+1),"(?:AirTop-Mesh|W447-Webasto)-"+VERSION+"\\.apk");
    }
    private static long rank(String s,String pattern){
        Matcher m=Pattern.compile(pattern).matcher(s);
        if(!m.matches())return -1;
        return 100000000L*Integer.parseInt(m.group(1))+10000L*Integer.parseInt(m.group(2))+
            (m.group(3)==null?0:Integer.parseInt(m.group(3)));
    }
}
