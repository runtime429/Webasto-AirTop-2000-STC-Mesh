package de.vito.fernwaerme;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.function.IntConsumer;
import static android.graphics.Shader.TileMode.CLAMP;

final class Cockpit {
    static final class Star extends View {
        Star(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        protected void onDraw(Canvas c){
            float s=Math.min(getWidth(),getHeight())/32f;
            c.translate((getWidth()-32*s)/2,(getHeight()-32*s)/2);c.scale(s,s);
            Paint p=new Paint(3);p.setShader(new LinearGradient(0,0,22,32,new int[]{-1,0xff9ca9ba,0xfff2f5f7,0xff8493a5},new float[]{0,.47f,.65f,1},CLAMP));
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.55f);c.drawCircle(16,16,14.8f,p);
            Path star=new Path();star.moveTo(16,1.5f);star.lineTo(17.6f,15.1f);star.lineTo(28.7f,23.4f);
            star.lineTo(16,17.9f);star.lineTo(3.3f,23.4f);star.lineTo(14.4f,15.1f);star.close();
            p.setStyle(Paint.Style.FILL);c.drawPath(star,p);
        }
    }
    static final class Stage extends View {
        final Bitmap car;
        final Paint p=new Paint(3);
        boolean heating;
        Stage(Context context){
            super(context);
            BitmapFactory.Options o=new BitmapFactory.Options();o.inScaled=false;
            car=BitmapFactory.decodeResource(getResources(),R.drawable.vito_kompakt,o);
            setContentDescription("Vito W447 Kompakt, silberner Kastenwagen");
        }
        void showHeat(boolean value){if(heating!=value){heating=value;invalidate();}}
        protected void onMeasure(int ws,int hs){
            int w=MeasureSpec.getSize(ws);setMeasuredDimension(w,Math.round(w*195f/390));
        }
        void van(Canvas c){
            c.save();c.translate(19.5f,15);float k=351/VitoL1.WIDTH;c.scale(k,k);
            for(int i=1;i<VitoL1.SRC.length;i++){
                Rect source=new Rect(VitoL1.SRC[i-1],VitoL1.TOP,VitoL1.SRC[i],VitoL1.BOTTOM);
                RectF dest=new RectF(VitoL1.DST[i-1],0,VitoL1.DST[i]+.7f,source.height());
                c.drawBitmap(car,source,dest,p);
            }
            c.restore();
        }
        void glow(Canvas c,float x,float y,float w,float h,int[] stops){
            c.save();c.translate(x,y);c.scale(w,h);
            p.setShader(new RadialGradient(0,0,1,stops,null,CLAMP));c.drawCircle(0,0,1,p);
            c.restore();p.setShader(null);
        }
        protected void onDraw(Canvas c){
            float scale=getWidth()/390f;c.scale(scale,scale);
            p.reset();p.setFlags(3);
            glow(c,195,131,295,110,new int[]{0xff6490b9,0xff365675,0xff152331,0x00111b25});
            p.setShader(new LinearGradient(0,126,0,195,new int[]{0x99314c67,0xff0d1824,0xff090c10},null,CLAMP));
            c.drawRect(0,126,390,195,p);p.setShader(null);
            glow(c,195,154,184,15,new int[]{0xff000000,0xd9000000,0x00000000});
            c.save();c.translate(0,279);c.scale(1,-.78f);p.setAlpha(42);van(c);c.restore();
            p.setAlpha(255);p.setShader(new LinearGradient(0,156,0,195,0x00090c10,0xff090c10,CLAMP));
            c.drawRect(0,156,390,195,p);p.setShader(null);van(c);
            if(!heating)return;
            glow(c,154,50,24,20,new int[]{0x88ff983c,0x00ff983c});
            p.setColor(0xffffb578);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.2f);p.setStrokeCap(Paint.Cap.ROUND);
            for(int i=146;i<=162;i+=8){
                Path wave=new Path();wave.moveTo(i,60);wave.cubicTo(i-6,52,i+6,48,i,40);c.drawPath(wave,p);
            }
        }
    }
    static final class Line extends View {
        float fraction;
        Line(Context c){super(c);}
        void setProgress(int n){fraction=Math.min(1,Math.max(0,n/1000f));invalidate();}
        protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();Paint p=new Paint(3);p.setColor(0xff2c3540);
            c.drawRoundRect(0,h/3,w,h*2/3,h,h,p);
            if(fraction>0){
                p.setShader(new LinearGradient(0,0,w*fraction,0,0xff047ee3,0xff79d8ff,CLAMP));
                p.setShadowLayer(h*.4f,0,0,0x9913a0ff);c.drawRoundRect(0,h/3,w*fraction,h*2/3,h,h,p);
            }
        }
    }
    static final class Dial extends View {
        int value=24;String current="Aktuell –";
        final IntConsumer change;
        Dial(Context context,IntConsumer change){
            super(context);this.change=change;setLayerType(LAYER_TYPE_SOFTWARE,null);setClickable(true);
        }
        void set(int t,String now){
            value=t;current=now;setContentDescription("Solltemperatur "+value+" °C, "+now);invalidate();
        }
        protected void onMeasure(int ws,int hs){
            int w=MeasureSpec.getSize(ws);setMeasuredDimension(w,Math.round(w*310f/342));
        }
        public boolean onTouchEvent(MotionEvent e){
            float x=e.getX()*342/getWidth()-171,y=e.getY()*342/getWidth()-160;
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN&&(Math.hypot(x,y)<90||Math.hypot(x,y)>170))return false;
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP){
                getParent().requestDisallowInterceptTouchEvent(false);if(action==MotionEvent.ACTION_UP)performClick();return true;
            }
            getParent().requestDisallowInterceptTouchEvent(true);
            if(Math.hypot(x,y)>75){
                int t=DialScale.at(x,y);if(t!=value){change.accept(t);performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);}
            }
            return true;
        }
        public boolean performClick(){super.performClick();return true;}
        protected void onDraw(Canvas c){
            c.scale(getWidth()/342f,getWidth()/342f);
            Paint p=new Paint(3);p.setStrokeCap(Paint.Cap.ROUND);
            for(int i=0;i<=60;i++){
                c.save();c.rotate(140+i*260f/60,171,160);
                p.setStrokeWidth(i%5==0?1.55f:1);p.setColor(i%5==0?0xff93aac3:0xff435263);
                c.drawLine(323,160,i%5==0?313:318,160,p);c.restore();
            }
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(5);
            p.setShader(new LinearGradient(38,0,303,0,new int[]{0xff1597ff,0xff88d7ff,0xfffff1d2,0xffff854e},new float[]{0,.45f,.65f,1},CLAMP));
            p.setShadowLayer(10,0,0,0x8841bcff);c.drawArc(41,30,301,290,140,260,false,p);
            p.setShader(null);p.setStyle(Paint.Style.FILL);
            c.save();c.rotate(DialScale.degrees(value),171,160);
            int tint=value>20?0xffffac72:0xff42afff;
            p.setShadowLayer(14,0,0,tint);p.setColor(Color.WHITE);c.drawCircle(301,160,9,p);
            p.clearShadowLayer();p.setColor(tint);c.drawCircle(301,160,5,p);c.restore();
            p.setTextAlign(Paint.Align.CENTER);p.setTextSize(13);p.setColor(0xffb5c5d6);
            c.drawText("5°",65,270,p);c.drawText("35°",277,270,p);
            c.drawText("Solltemperatur",171,110,p);c.drawText(current,171,225,p);
            p.setTypeface(Typeface.create("sans-serif-light",0));p.setColor(0xfff4f7fb);
            String n=String.valueOf(value);p.setTextSize(72);float w=p.measureText(n);
            p.setTextSize(31);float u=p.measureText("°C");
            c.drawText("°C",174+w/2,172,p);p.setTextSize(72);c.drawText(n,168-u/2,191,p);
        }
    }
}
