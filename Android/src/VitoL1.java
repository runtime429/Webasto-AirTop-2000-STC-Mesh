package de.vito.fernwaerme;

// Side elevation, nose to the right. Mercedes-Benz Vito Panel Van L1,
// May 2021 brochure p. 22. Dimensions in mm, source anchors in pixels.
final class VitoL1 {
    static final int REAR=800, BASE=3200, FRONT=895, HEIGHT=1910;
    static final int LENGTH=REAR+BASE+FRONT;
    static final int TOP=30, BOTTOM=786, ROOF=44, GROUND=778;
    static final float UNIT=(GROUND-ROOF)/(float)HEIGHT;
    static final float WIDTH=LENGTH*UNIT;
    // Keep the 312 px around each hub at the same scale as the vertical axis.
    static final int[] SRC={120,274,586,1470,1782,1934};
    static final float[] DST={0,REAR*UNIT-156,REAR*UNIT+156,
        (REAR+BASE)*UNIT-156,(REAR+BASE)*UNIT+156,WIDTH};
    static float position(int x){
        for(int i=1;i<SRC.length;i++){
            if(x<=SRC[i])return DST[i-1]+(x-SRC[i-1])*(DST[i]-DST[i-1])/(SRC[i]-SRC[i-1]);
        }
        return WIDTH;
    }
}
