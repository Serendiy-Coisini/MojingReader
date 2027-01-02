package io.mojing.reader.lite;

import android.animation.*;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.util.function.IntConsumer;
import org.json.JSONObject;
import static io.mojing.reader.lite.Library.*;

final class Shelf extends View {
    final Main host;final List<JSONObject> list;final Paint paint=new Paint(3);
    final GestureDetector gestures;IntConsumer change;float pos,factor;int focus;ValueAnimator animation;
    final ArrayList<Volume> visible=new ArrayList<>();
    class Volume {
        int index;float x,y,a,b,h,w,weight;
        Volume(int i,float width){
            index=i;float d=i-pos,t=Math.max(0,1-Math.abs(d));weight=t*t*(3-2*t);
            x=width/2-46+d*26+Math.min(1,Math.max(0,d))*71;
            h=170+i*7%11;y=313-h-78*weight+Math.abs(d)*1.5f;
            a=63+13*weight;b=29+6*weight;w=15+Math.min(3,list.get(i).optInt("count")/450);
        }
        boolean hit(float px,float py){
            float u=px-x,v=py-y;
            return u>=0&&u<w+a&&v>=-Math.min(u,a)*b/a&&v<=h-Math.max(0,u-w)*b/a;
        }
    }
    Shelf(Main context,List<JSONObject> books,int start){
        super(context);host=context;list=books;pos=focus=start;
        setClickable(true);setFocusable(true);setContentDescription(str(list.get(focus),"name"));
        gestures=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){cancel();return true;}
            public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){move(pos+dx/(factor*36));return true;}
            public boolean onFling(MotionEvent a,MotionEvent b,float vx,float vy){go(Math.round(pos-Math.max(-4,Math.min(4,vx/factor/450))));return true;}
            public boolean onSingleTapUp(MotionEvent e){return tap(e,false);}
            public void onLongPress(MotionEvent e){tap(e,true);}
        });
    }
    int clamp(int i){return Math.min(list.size()-1,Math.max(0,i));}
    @Override protected void onDetachedFromWindow(){cancel();super.onDetachedFromWindow();}
    void cancel(){if(animation!=null){animation.cancel();animation=null;}}
    void move(float p){
        pos=Math.max(0,Math.min(p,list.size()-1));int i=Math.round(pos);
        if(i!=focus){focus=i;change.accept(i);setContentDescription(str(list.get(i),"name"));}
        invalidate();
    }
    void jump(int i){cancel();move(i);}
    void go(int i){cancel();animation=ValueAnimator.ofFloat(pos,clamp(i));animation.setDuration(270);
        animation.addUpdateListener(a->move((float)a.getAnimatedValue()));animation.start();}
    @Override public boolean performClick(){super.performClick();host.open(list.get(focus));return true;}
    boolean tap(MotionEvent e,boolean hold){
        float x=e.getX()/factor,y=(e.getY()-getHeight()/2f)/factor+175;
        for(int j=visible.size()-1;j>=0;j--){
            Volume s=visible.get(j);if(s.hit(x,y)){
                if(hold)host.manage(list.get(s.index));else if(focus==s.index)performClick();else go(s.index);return true;
            }
        }
        return true;
    }
    @Override public boolean onTouchEvent(MotionEvent e){gestures.onTouchEvent(e);
        if((e.getAction()==1||e.getAction()==3)&&(animation==null||!animation.isRunning()))go(focus);return true;}
    void rect(Canvas c,float l,float t,float r,float b,int color){paint.setColor(color);c.drawRect(l,t,r,b,paint);}
    void paper(Canvas c,float l,float t,float r,float b,int color){
        rect(c,l,t,r,b,color);paint.setStrokeWidth(.6f);paint.setStyle(Paint.Style.STROKE);paint.setColor(0xffcbc9bc);c.drawRect(l,t,r,b,paint);paint.setStyle(Paint.Style.FILL);
    }
    void label(Canvas c,String txt,float x,float y,float size,int color,boolean bold){
        paint.setTextAlign(Paint.Align.CENTER);paint.setColor(color);paint.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);paint.setTextSize(size);c.drawText(txt,x,y,paint);
    }
    @Override protected void onDraw(Canvas c){
        factor=Math.max(.01f,Math.min(Math.min(getWidth()/355f,getHeight()/345f),host.dp(1.45f)));
        float width=getWidth()/factor;
        c.save();c.translate(0,getHeight()/2f-175*factor);c.scale(factor,factor);
        for(float x=0;x<width;x+=39)rect(c,x,0,x+.48f,212,0x10605746);
        for(float y=30;y<210;y+=39)rect(c,0,y,width,y+.48f,0x10605746);
        int span=(int)(width/52)+3;visible.clear();
        for(int i=clamp(focus-span);i<=clamp(focus+span);i++)visible.add(new Volume(i,width));
        visible.sort(Comparator.comparingDouble(s->s.weight));
        for(Volume v:visible){
            JSONObject book=list.get(v.index);String name=str(book,"name");int color=host.coverColor(book);
            float h=v.h,w=v.w,a=v.a,b=v.b;
            c.save();c.translate(v.x,v.y);
            for(int k=1;k<=6;k++){paint.setColor(0x06000000);c.drawOval(2-k,h-4+k/2f,a+k,h+2+k,paint);}
            c.save();c.skew(-a/b,0);paper(c,0,-b,w,0,0xffedede5);rect(c,3,-b,4,0,0xfffcfcf7);c.restore();
            paper(c,0,0,w,h,0xfffffef7);rect(c,1,0,2,h,0x11000000);
            label(c,String.format(Locale.ROOT,"%02d",v.index+1),w/2,14,v.index>98?5:7,Main.MUTED,false);
            int count=Math.min(10,name.codePointCount(0,name.length())),off=0;
            for(int j=0;j<count;j++){
                int end=name.offsetByCodePoints(off,1);
                label(c,j==9&&end<name.length()?"…":name.substring(off,end),w/2,h/2+4+(j-(count-1)/2f)*11.5f,10,Main.INK,true);off=end;
            }
            paint.setColor(color);c.drawCircle(w/2,h-10,2,paint);
            rect(c,2,h-17,2+(w-4)*(host.chapter(book)+1f)/Math.max(1,book.optInt("count")),h-16,color);
            c.translate(w,0);c.skew(0,-b/a);paper(c,0,0,a,h,0xfffffef9);
            label(c,String.format(Locale.ROOT,"N O . %03d",v.index+1),24,15,7,Main.MUTED,false);
            Bitmap image=host.cover(book);
            if(image!=null)c.drawBitmap(image,null,new RectF(6,24,a-6,h-24),null);
            else{
                rect(c,6,24,a-6,h-24,color);paint.setColor(0xffeee5cc);c.drawCircle(a*.62f,49,10,paint);
                for(int k=0;k<3;k++){
                    Path path=new Path();path.moveTo(6,h-24);path.lineTo(6,85+k*16);path.quadTo(a*.48f,46+k*25,a-6,93+k*14);path.lineTo(a-6,h-24);path.close();
                    paint.setColor(k==0?0x55ffffff:k==1?0x44ffffff:color);c.drawPath(path,paint);
                }
                label(c,name.substring(0,name.offsetByCodePoints(0,Math.min(count,5))),a/2,h-35,9,Color.WHITE,true);
            }
            label(c,"M O J I N G",a/2,h-10,6,Main.MUTED,false);c.restore();
        }
        c.restore();
    }
}
