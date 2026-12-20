package de.vito.fernwaerme;

import java.util.Arrays;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class NodePair {
    final int role;
    private final byte[] identity, other;
    private final boolean paired;

    static boolean valid(byte[] identity){
        int n=ByteBuffer.wrap(identity).order(ByteOrder.LITTLE_ENDIAN).getInt();
        return n!=0&&n!=-1&&!Arrays.equals(new byte[32],Arrays.copyOfRange(identity,4,36));
    }
    NodePair(byte[] b,int expected,int op){
        if(b==null||b.length!=80||b[0]!=0||b[1]!=87||b[2]!=52||b[3]!=op||
           b[4]!=expected||(expected!=1&&expected!=2)||b[5]!=9||b[7]!=0)
            throw new IllegalArgumentException("Board oder Firmware passt nicht.");
        if(b[6]==3)throw new IllegalArgumentException("Profil prüfen · GPS nicht vorhanden, serielles Modul aus, Bluetooth nur am XIAO aktiv.");
        if(b[6]!=0&&b[6]!=1)throw new IllegalArgumentException("Identität oder Gerätespeicher prüfen.");
        role=expected;paired=b[6]==1;
        identity=Arrays.copyOfRange(b,8,44);
        other=Arrays.copyOfRange(b,44,80);
        if(!valid(identity)||(paired?!valid(other):!Arrays.equals(other,new byte[36])))
            throw new IllegalArgumentException("Ungültige Identität.");
    }
    String label(){return (role==1?"XIAO":"T114")+String.format(Locale.ROOT," !%08x",ByteBuffer.wrap(identity).order(ByteOrder.LITTLE_ENDIAN).getInt());}
    boolean same(NodePair p){return p!=null&&role==p.role&&Arrays.equals(identity,p.identity);}
    boolean accepts(NodePair p){
        return p!=null&&role!=p.role&&!Arrays.equals(Arrays.copyOf(identity,4),Arrays.copyOf(p.identity,4))&&
            !Arrays.equals(Arrays.copyOfRange(identity,4,36),Arrays.copyOfRange(p.identity,4,36))&&
            (!paired||Arrays.equals(other,p.identity));
    }
    boolean bound(NodePair p){return paired&&accepts(p);}
    byte[] request(NodePair p){
        if(!accepts(p)||!p.accepts(this))throw new IllegalArgumentException("Abweichende Zuordnung · kein Überschreiben.");
        byte[] b=new byte[80];b[1]=87;b[2]=52;b[3]=8;b[4]=(byte)role;b[5]=9;
        System.arraycopy(identity,0,b,8,36);System.arraycopy(p.identity,0,b,44,36);
        return b;
    }
}
