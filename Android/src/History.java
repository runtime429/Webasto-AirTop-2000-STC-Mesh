package de.vito.fernwaerme;
import java.util.ArrayList;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.Date;

// Owned by one foreground service. UI thread only. No files or saved state.
final class History {
    static final long GREY_AFTER=60000L, MAX_SPAN=95000L;
    static final class Point {
        final long elapsed,wall;
        final int temp,mv,watts;
        final boolean join;
        Point(long elapsed,long wall,Wire.Result r,boolean join){
            this.elapsed=elapsed;this.wall=wall;temp=r.temp;mv=r.mv;watts=r.watts;this.join=join;
        }
        float value(int series){return series==0?temp:series==1?mv/1000f:watts<0?Float.NaN:watts;}
    }
    final ArrayList<Point> points=new ArrayList<>();
    private boolean broken=true;
    boolean hasBreak;
    private Wire.Result latest;
    Point last(){return points.isEmpty()?null:points.get(points.size()-1);}
    boolean old(long now){return last()!=null&&now-last().elapsed>=GREY_AFTER;}
    long untilOld(long now){return last()==null?0:Math.max(0,last().elapsed+GREY_AFTER-now);}
    String title(long now,int target){
        Point p=last();
        String s=p==null?"Ist –":(old(now)?"Zuletzt ":"Ist ")+p.temp+" °C";
        return target>0?s+" · Soll "+target+" °C":s;
    }
    String timestamp(){
        Point p=last();
        return p==null?"–":new SimpleDateFormat("HH:mm:ss",Locale.GERMANY).format(new Date(p.wall));
    }
    void gap(){broken=true;latest=null;}
    void accept(Wire.Result r,boolean missing,long elapsed,long wall){
        if(missing||r!=null&&!r.active()&&!Monitoring.measured(r)){gap();return;}
        if(!Monitoring.measured(r)){if(r!=null)latest=null;return;}
        Point p=last();
        boolean join=r.active()&&!broken&&p!=null&&elapsed>=p.elapsed&&elapsed-p.elapsed<MAX_SPAN;
        if(p!=null&&!join)hasBreak=true;
        points.add(new Point(elapsed,wall,r,join));
        broken=!r.active();latest=r;
    }
    Wire.Result current(long elapsed){
        if(latest==null||last()==null||old(elapsed))return null;
        return latest;
    }
    // All plots share x positions. Never generate readings across missing spans.
    float[] axis(boolean shorten){
        int n=points.size();float[] x=new float[n];
        if(n==1){x[0]=.5f;return x;}
        if(n==0)return x;
        double span=0;
        for(int i=1;i<n;i++){
            Point p=points.get(i);
            long dt=Math.max(1,p.elapsed-points.get(i-1).elapsed);
            span+=shorten&&!p.join?Math.min(dt,30000L):dt;
            x[i]=(float)span;
        }
        for(int i=1;i<n;i++)x[i]/=x[n-1];
        return x;
    }
    void clear(){gap();points.clear();hasBreak=false;}
}
