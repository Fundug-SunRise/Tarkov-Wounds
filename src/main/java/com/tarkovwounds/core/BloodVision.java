package com.tarkovwounds.core;

public final class BloodVision {
    private BloodVision() {}
    public static float darkness(float blood,double start,double moderate,double severe,double critical) {
        double a=Math.max(1,start), b=Math.min(a-.1,moderate), c=Math.min(b-.1,severe), d=Math.min(c-.1,critical);
        return (float)(.16*ramp(blood,a,b)+.28*ramp(blood,b,c)+.33*ramp(blood,c,d)+.23*ramp(blood,d,0));
    }
    private static double ramp(float value,double hi,double lo) {
        double t=Math.clamp((hi-value)/(hi-lo),0,1);
        return t*t*(3-2*t);
    }
}
