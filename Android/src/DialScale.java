package de.vito.fernwaerme;
final class DialScale {
    static int limit(int n,int max){return Math.max(5,Math.min(max,n));}
    static float degrees(int value){return 140+(limit(value,35)-5)*260f/30;}
    static int at(double x,double y){
        double a=(Math.toDegrees(Math.atan2(y,x))+220)%360;
        if(a>310)return 5;
        return limit(5+(int)Math.round(a*30/260),35);
    }
}
