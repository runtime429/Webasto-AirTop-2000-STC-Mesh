package de.vito.fernwaerme;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.widget.Switch;
import java.util.Date;
import java.util.Locale;

final class SensorChart extends View {
    private static final int CARD=0xff141b24,INK=0xfff4f7fb,MUTED=0xffb0bfd0,WHITE=Color.WHITE;
    private final Switch shortGaps;
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final java.text.SimpleDateFormat time=new java.text.SimpleDateFormat("HH:mm:ss",Locale.GERMANY);
    SensorChart(Context context,Switch compact){
        super(context);shortGaps=compact;
        setContentDescription("Verlauf von Temperatur, Spannung und Heizleistung. Unterbrechungen zeigen fehlende Messwerte.");
    }
    void label(Canvas c,String s,float x,float y,int size,int color,Paint.Align align){
        p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);p.setTextAlign(align);
        p.setTextSize(dp(size));c.drawText(s,x,y,p);
    }
    String value(int series,float v){
        if(Float.isNaN(v))return "– W";
        return String.format(Locale.GERMANY,series==0?"%.0f °C":series==1?"%.2f V":"%.0f W",v);
    }
    protected void onDraw(Canvas c){
        Session s=Session.current;
        if(s==null||s.history.last()==null||getWidth()<=dp(72))return;
        History h=s.history;
        int n=h.points.size();
        float[] positions=h.axis(shortGaps.isChecked());
        float x0=dp(16),x1=getWidth()-x0,w=x1-x0;
        for(int j=0;j<3;j++){
            float top=j*dp(194),bottom=top+dp(180),y0=top+dp(66),y1=top+dp(139);
            int color=j==0?0xffffac71:j==1?0xff59c7ff:0xff61d8b0;
            p.setStyle(Paint.Style.FILL);p.setColor(CARD);p.setShader(null);
            c.drawRoundRect(0,top,getWidth(),bottom,dp(14),dp(14),p);
            float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;
            for(History.Point d:h.points){
                float v=d.value(j);
                if(!Float.isNaN(v)){lo=Math.min(lo,v);hi=Math.max(hi,v);}
            }
            label(c,j==0?"Temperatur":j==1?"Spannung":"Heizleistung",x0,top+dp(25),16,INK,Paint.Align.LEFT);
            label(c,value(j,h.last().value(j)),x1,top+dp(25),17,color,Paint.Align.RIGHT);
            if(lo>hi){
                label(c,"Keine Leistungswerte · T114 ab R16",x0,top+dp(96),13,MUTED,Paint.Align.LEFT);
                continue;
            }
            String range=hi==lo?(n==1?"Einzelmessung":"Konstant"):value(j,lo)+"  –  "+value(j,hi);
            label(c,range,x0,top+dp(45),12,MUTED,Paint.Align.LEFT);
            p.setStrokeWidth(dp(1));p.setColor(0x24b1c8de);
            for(int i=0;i<3;i++){float y=y0+(y1-y0)*i/2;c.drawLine(x0,y,x1,y,p);}
            if(j==2){lo=0;hi=Math.max(2000,hi);}
            float amplitude=hi-lo;
            Path trace=new Path(),shade=new Path();
            float prevX=0,startX=0,prevY=0,lastY=0;
            int previous=-1;
            for(int i=0;i<n;i++){
                History.Point point=h.points.get(i);
                if(Float.isNaN(point.value(j)))continue;
                float x=x0+w*positions[i];
                float y=amplitude==0?(y0+y1)/2:y1-(point.value(j)-lo)/amplitude*(y1-y0);
                if(previous<0||previous!=i-1||!point.join){
                    if(previous>=0){
                        shade.lineTo(prevX,y1);shade.lineTo(startX,y1);shade.close();
                        // Leave the plot empty across the break. Mark just the ends.
                        p.setColor(color);c.drawCircle(prevX,prevY,dp(2),p);
                        if(x-prevX>=dp(14)){
                            float mid=(prevX+x)/2;
                            p.setColor(0xff718093);p.setStrokeWidth(dp(1));
                            for(int k=-2;k<=2;k+=4)c.drawLine(mid+dp(k-1),y1+dp(3),mid+dp(k+1),y1-dp(3),p);
                        }
                    }
                    startX=x;shade.moveTo(x,y1);shade.lineTo(x,y);trace.moveTo(x,y);
                    p.setColor(color);c.drawCircle(x,y,dp(2),p);
                }else{shade.lineTo(x,y);trace.lineTo(x,y);}
                previous=i;prevX=x;prevY=lastY=y;
            }
            shade.lineTo(prevX,y1);shade.lineTo(startX,y1);shade.close();
            p.setColor(WHITE);
            p.setShader(new LinearGradient(0,y0,0,y1,(color&0xffffff)|0x2b000000,color&0xffffff,Shader.TileMode.CLAMP));
            c.drawPath(shade,p);p.setShader(null);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(color);
            p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);c.drawPath(trace,p);
            p.setStyle(Paint.Style.FILL);p.setColor((color&0xffffff)|0x38000000);
            c.drawCircle(prevX,lastY,dp(7),p);p.setColor(color);c.drawCircle(prevX,lastY,dp(3),p);
            if(n>1){
                label(c,time.format(new Date(h.points.get(0).wall)),x0,top+dp(165),11,MUTED,Paint.Align.LEFT);
                label(c,h.timestamp(),x1,top+dp(165),11,MUTED,Paint.Align.RIGHT);
            }else label(c,h.timestamp(),(x0+x1)/2,top+dp(165),11,MUTED,Paint.Align.CENTER);
        }
    }
}
