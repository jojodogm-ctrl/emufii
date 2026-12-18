// SPDX-License-Identifier: GPL-3.0-only
// Brightness contract from WiiDS c13ad40 aurora.cpp:585-682.
package eu.emufii.app.retro.companion.brawl;

/** Measures an observed host picture. Caller owns PixelCopy and capture timing. */
public final class BrawlPresentationProbe {
    private BrawlPresentationProbe() {}
    public static int level(int[] argb,int width,int height) {
        if(argb==null||width<16||height<16||(long)width*height!=argb.length)return -1;
        int[] histogram=new int[256];int samples=0;
        for(int row=0;row<12;row++){
            int y=height*(2*row+1)/24;
            for(int x=0;x<width;x+=2){
                int c=argb[y*width+x],r=(c>>>16)&255,g=(c>>>8)&255,b=c&255;
                histogram[(54*r+183*g+19*b)>>8]++;samples++;
            }
        }
        int above=0;
        for(int level=255;level>=0;level--){above+=histogram[level];if((long)above*200>=samples)return level;}
        return -1;
    }
}
