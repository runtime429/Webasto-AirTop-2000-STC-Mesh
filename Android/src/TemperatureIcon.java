package de.vito.fernwaerme;
import android.graphics.*;
import android.graphics.drawable.Icon;

final class TemperatureIcon {
    // Alpha silhouette. Android applies its status bar tint.
    static Icon make(int temp,boolean old){
        String text=Integer.toString(temp)+"°";
        Bitmap mask=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
        mask.setDensity(Bitmap.DENSITY_NONE);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setColor(Color.WHITE);
        paint.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));
        paint.setTextSize(96);
        Rect b=new Rect();
        paint.getTextBounds(text,0,text.length(),b);
        paint.setTextSize(96f*Math.min(90f/Math.max(1,b.width()),78f/Math.max(1,b.height())));
        paint.getTextBounds(text,0,text.length(),b);
        Canvas canvas=new Canvas(mask);
        canvas.drawText(text,48f-b.exactCenterX(),(old?42f:48f)-b.exactCenterY(),paint);
        if(old){
            paint.setStrokeWidth(6);paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(18,90,78,90,paint);
        }
        return Icon.createWithBitmap(mask);
    }
}
