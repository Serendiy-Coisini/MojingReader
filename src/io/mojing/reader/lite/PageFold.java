package io.mojing.reader.lite;

import android.animation.*;
import android.graphics.*;
import android.view.*;
import android.widget.FrameLayout;

/** One captured page per turn. The next page remains live under the fold. */
final class PageFold extends View {
    private final Bitmap sheet;
    private final Paint back=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade=new Paint();
    private final Path edge=new Path();
    private final boolean reverse;
    private float progress;

    private PageFold(FrameLayout host,Bitmap page,boolean backwards){
        super(host.getContext());sheet=page;reverse=backwards;
        int paper=page.getPixel(0,page.getHeight()/2);
        back.setShader(new LinearGradient(0,0,120,0,new int[]{paper,0xffc2baa6,0xffeee9d9},null,Shader.TileMode.CLAMP));
        shade.setShader(new LinearGradient(0,0,72,0,0x66000000,0,Shader.TileMode.CLAMP));
    }
    static void start(FrameLayout host,boolean reverse,int ms,Runnable turn){
        int w=host.getWidth(),h=host.getHeight();
        if(w<=0||h<=0||!ValueAnimator.areAnimatorsEnabled()){turn.run();return;}
        for(int i=host.getChildCount()-1;i>=0;i--)if(host.getChildAt(i) instanceof PageFold)host.removeViewAt(i);
        float scale=Math.min(1f,(float)Math.sqrt(1800000.0/w/h));
        Bitmap bm;
        try{bm=Bitmap.createBitmap((int)(w*scale),(int)(h*scale),Bitmap.Config.RGB_565);}
        catch(OutOfMemoryError e){turn.run();return;}
        Canvas c=new Canvas(bm);c.scale(scale,scale);c.drawColor(Color.WHITE);host.draw(c);
        turn.run();PageFold fold=new PageFold(host,bm,reverse);host.addView(fold,host.getChildCount()-1,new FrameLayout.LayoutParams(w,h));
        ValueAnimator animation=ValueAnimator.ofFloat(0,1);animation.setDuration(ms);
        animation.addUpdateListener(v->{fold.progress=(float)v.getAnimatedValue();fold.invalidate();});
        animation.addListener(new AnimatorListenerAdapter(){public void onAnimationEnd(Animator v){host.removeView(fold);}});
        animation.start();
    }
    private final RectF dest=new RectF();
    protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),p=progress;
        if(reverse)c.scale(-1,1,w/2,0);
        float x=w*(1-p),k=Math.min(w*.13f,w*.46f*Math.min(p,1-p));
        edge.reset();edge.moveTo(0,0);edge.lineTo(x+k,0);edge.lineTo(x-k,h);edge.lineTo(0,h);edge.close();
        c.save();c.clipPath(edge);
        if(reverse)c.scale(-1,1,w/2,0);
        dest.set(0,0,w,h);c.drawBitmap(sheet,null,dest,null);c.restore();
        c.translate(x+k,0);c.skew(-2*k/h,0);
        c.drawRect(0,0,72,h,shade);c.scale(k/120,1);c.drawRect(-1,0,120,h,back);
    }
}
