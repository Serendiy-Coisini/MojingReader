package io.mojing.reader.lite;

import static io.mojing.reader.lite.Library.*;
import static io.mojing.reader.lite.Main.*;
import android.app.*;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.os.*;
import android.speech.tts.*;
import android.text.*;
import android.text.style.*;
import android.util.*;
import java.io.*;
import java.util.*;
import org.json.*;

final class Reader {
    final Main a;
    final JSONObject book;
    final JSONArray toc;
    final FrameLayout root,menu;
    final ImageView paper;
    final LinearLayout page;
    final TextView header,footer,body;
    final ScrollView scroll;
    final View hline,fline;
    int index=-1,generation,spoken,speechRun;
    boolean auto,talking,ready,loading,dead,laidOut;
    String raw="";
    TextToSpeech voice;
    Reader(Main host){
        a=host;book=a.current;toc=a.chapters;root=new FrameLayout(a);menu=new FrameLayout(a);page=a.col();
        paper=new ImageView(a);paper.setScaleType(ImageView.ScaleType.CENTER_CROP);root.addView(paper);root.addView(page);
        header=a.text("",12,MUTED);footer=a.text("",12,MUTED);footer.setGravity(Gravity.END);
        hline=new View(a);fline=new View(a);page.addView(header);page.addView(hline,-1,1);
        body=a.text("",23,INK);scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.addView(body);a.fill(page,scroll);
        page.addView(fline,-1,1);page.addView(footer);
        GestureDetector gestures=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(android.view.MotionEvent e){return true;}
            @Override public boolean onSingleTapUp(android.view.MotionEvent e){
                float x=e.getX()/scroll.getWidth();
                if(auto||talking||x>.28&&x<.72)toggleMenu();else turn(x<.28?-1:1);return true;
            }
            @Override public boolean onFling(android.view.MotionEvent from,android.view.MotionEvent to,float vx,float vy){
                if(Math.abs(vx)>Math.abs(vy)*1.4f&&Math.abs(vx)>240){turn(vx<0?1:-1);return true;}
                if(vy<-900&&scroll.getScrollY()>=max()-2&&index+1<toc.length())show(index+1,0,false);
                else if(vy>900&&scroll.getScrollY()==0&&index>0)show(index-1,1,false);
                return false;
            }
        });
        scroll.setOnTouchListener((v,e)->{gestures.onTouchEvent(e);return false;});
        scroll.setOnScrollChangeListener((v,x,y,px,py)->{status();a.main.removeCallbacks(persist);a.main.postDelayed(persist,500);});
        root.addView(menu);menu.setOnClickListener(v->hide());menu.setBackgroundColor(0x26000000);hide();
        a.setContentView(root);insets();restyle();a.decor.requestApplyInsets();
    }
    final Runnable persist=this::savePlace;
    int p(String key,int def){return a.pref(key,def);}
    int dp(int value){return a.dp(value);}
    int max(){return Math.max(0,body.getHeight()-scroll.getHeight());}
    double fraction(){return max()==0?0:(double)scroll.getScrollY()/max();}
    void insets(){page.setPadding(0,a.insetTop,0,a.insetBottom);menu.setPadding(dp(12),a.insetTop+dp(10),dp(12),a.insetBottom+dp(10));}
    void savePlace(){
        if(dead||!laidOut||index<0)return;
        set(book,"at",index);set(book,"fraction",fraction());a.persist();
    }
    void status(){
        if(index<0)return;
        String label=(index+1)+" / "+toc.length()+" 章       "+Math.round((index+fraction())*1000/toc.length())/10f+"%";
        if(!footer.getText().toString().equals(label))footer.setText(label);
    }
    void bars(TextView v,View line,String key,String l,int color){
        v.setTextColor(color);v.setAlpha(.76f);
        v.setPadding(dp(p(key+"L",16)),dp(p(key+"T",5)),dp(p(key+"R",16)),dp(p(key+"B",5)));
        v.setVisibility(p(key,1)==1?0:8);line.setBackgroundColor(color);line.setAlpha(.26f);
        line.setVisibility(p(key,1)==1&&p(l,0)==1?0:8);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
    }
    void restyle(){
        double at=fraction();int theme=p("paper",0),font=p("font",0);
        int bg=new int[]{0xff173138,0xfff6eedb,0xffd2e5d5,0xff191c1c,0xff292b2b}[theme];
        int ink=theme==1||theme==2?INK:0xfff3f6ee;
        String custom=a.prefs.getString("ink","");if(!custom.isEmpty()&&theme!=3)ink=Color.parseColor(custom);
        root.setBackgroundColor(bg);paper.setImageDrawable(null);
        try{
            if(theme==0)try(InputStream in=a.getAssets().open("rain.jpg")){paper.setImageBitmap(BitmapFactory.decodeStream(in));}
            if(theme==4)paper.setImageBitmap(Main.decode(new File(a.home,"paper"),1300));
        }catch(Exception e){a.toast("背景加载失败");}
        paper.setAlpha(p("opacity",100)/100f);
        Window w=a.getWindow();
        WindowManager.LayoutParams params=w.getAttributes();params.screenBrightness=p("light",0)==0?-1:p("light",0)/100f;w.setAttributes(params);
        if(p("awake",0)>0)w.addFlags(128);else w.clearFlags(128);
        boolean light=theme==1||theme==2;
        w.getInsetsController().setSystemBarsAppearance(light?24:0,24);
        bars(header,hline,"header","hline",ink);bars(footer,fline,"footer","fline",ink);
        body.setTextColor(ink);body.setTextSize(p("size",23));
        Typeface tf=font==1?Typeface.SERIF:Typeface.DEFAULT;
        if(font==2)try{tf=Typeface.createFromFile(new File(a.home,"font"));}catch(Exception ignored){}
        body.setTypeface(tf,p("bold",0)==1?Typeface.BOLD:Typeface.NORMAL);
        body.setLetterSpacing(p("space",0)*.01f);body.setLineSpacing(dp(p("line",15)),1);
        body.setPadding(dp(p("left",16)),dp(p("top",16)),dp(p("right",16)),dp(p("bottom",16)));
        if(index>=0)render(at,false);
    }
    void render(double at,boolean resume){
        laidOut=false;String title=str(toc.optJSONObject(index),"title");
        header.setText(str(book,"name")+"   /   "+title);
        SpannableStringBuilder text=new SpannableStringBuilder();
        if(p("heading",1)==1){
            int start=text.length();text.append(title).append('\n');
            text.setSpan(new StyleSpan(Typeface.BOLD),start,text.length(),33);
            text.setSpan(new AbsoluteSizeSpan(p("size",23)+p("headSize",4),true),start,text.length(),33);
            text.setSpan((LineHeightSpan)(s,st,end,v,y,fm)->{
                if(st==0){fm.top-=dp(p("headTop",8));fm.ascent-=dp(p("headTop",8));}
                if(end>0&&s.charAt(end-1)=='\n'){fm.bottom+=dp(p("headBottom",18));fm.descent+=dp(p("headBottom",18));}
            },start,text.length(),33);
        }
        int begin=text.length();String prefix="　　　　".substring(0,p("indent",2));
        for(String para:raw.split("\n"))if(!para.trim().isEmpty())text.append(prefix).append(para.trim()).append('\n');
        if(text.length()>begin)text.setSpan((LineHeightSpan)(s,st,end,v,y,fm)->{
            if(end>0&&s.charAt(end-1)=='\n'){fm.descent+=dp(p("para",15));fm.bottom+=dp(p("para",15));}
        },begin,text.length(),33);
        int g=generation;
        body.setText(text);body.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){
                body.getViewTreeObserver().removeOnPreDrawListener(this);
                if(g!=generation||dead)return true;
                scroll.scrollTo(0,(int)(max()*at));laidOut=true;status();savePlace();
                if(resume&&talking){spoken=0;speakNext();}
                return true;
            }
        });
    }
    void show(int i,double at,boolean resume){
        if(i<0||i>=toc.length()){stop();a.toast(i<0?"已是第一章":"已到书末");return;}
        hide();if(!resume)stop();savePlace();loading=true;int g=++generation;
        JSONObject src=a.lookup(book);header.setText("正在打开 · "+str(toc.optJSONObject(i),"title"));
        a.io.execute(()->{
            try{
                String data=a.load(book,toc,i,src);
                a.main.post(()->{if(dead||generation!=g)return;loading=false;index=i;raw=data;render(at,resume);});
            }catch(Exception e){a.main.post(()->{
                if(dead||generation!=g)return;
                loading=false;stop();header.setText("读取失败");
                new AlertDialog.Builder(a).setTitle("无法打开章节").setMessage(a.err(e))
                    .setPositiveButton("重试",(d,j)->show(i,at,false)).setNeutralButton("目录",(d,j)->directory())
                    .setNegativeButton("返回",(d,j)->{if(index<0)exit();}).show();
            });}
        });
    }
    void turn(int step){
        if(loading||index<0)return;stop();
        int y=scroll.getScrollY(),h=Math.max(1,scroll.getHeight()-body.getLineHeight());
        if(step>0&&y>=max()-1||step<0&&y<=1){show(index+step,step<0?1:0,false);return;}
        int target=Math.max(0,Math.min(max(),y+h*step));
        int mode=p("animation",0),time=p("duration",230);
        if(mode==4)PageFold.start(root,step<0,time,()->scroll.scrollTo(0,target));
        else if(mode==0)scroll.smoothScrollTo(0,target);
        else{
            scroll.scrollTo(0,target);
            if(mode!=3){scroll.animate().cancel();scroll.setTranslationX(step*scroll.getWidth()*(mode==1?.85f:.25f));scroll.setAlpha(.35f);
                scroll.animate().translationX(0).alpha(1).setDuration(time).start();}
        }
    }
    void directory(){
        stop();String[] labels=new String[toc.length()];
        for(int i=0;i<labels.length;i++)labels[i]=(part(a.folder(book),i).isFile()?"✓  ":"    ")+str(toc.optJSONObject(i),"title");
        new AlertDialog.Builder(a).setTitle("章节目录").setSingleChoiceItems(labels,Math.max(index,0),(dlg,i)->{dlg.dismiss();show(i,0,false);}).setNegativeButton("取消",null).show();
    }
    void bookmarks(){
        JSONArray marks=book.optJSONArray("marks");
        if(marks==null){marks=new JSONArray();set(book,"marks",marks);}
        JSONArray items=marks;String[] labels=new String[items.length()+1];labels[0]="＋ 添加当前位置";
        for(int i=1;i<labels.length;i++)labels[i]=str(items.optJSONObject(i-1),"title");
        a.choice("书签",labels,i->{
            if(i==0){items.put(obj("chapter",index,"pos",fraction(),"title",str(toc.optJSONObject(index),"title")+" · "+Math.round(fraction()*100)+"%"));a.persist();a.toast("已添加");}
            else a.choice(labels[i],new String[]{"跳转","删除"},n->{if(n==0){JSONObject m=items.optJSONObject(i-1);show(m.optInt("chapter"),m.optDouble("pos"),false);}else{items.remove(i-1);a.persist();}});
        });
    }
    void search(){
        a.input("书内查找 · 仅本地或已缓存章节","",s->{
            if(s.isEmpty())return;
            ArrayList<Integer> hits=new ArrayList<>();
            a.work("正在搜索…",()->{
                List<String> labels=new ArrayList<>();
                for(int i=0;i<toc.length()&&hits.size()<200;i++){
                    File f=part(a.folder(book),i);if(!f.isFile())continue;
                    String data=read(f);int pos=data.indexOf(s);
                    if(pos>=0){hits.add(i);labels.add(str(toc.optJSONObject(i),"title")+"\n"+data.substring(Math.max(0,pos-12),Math.min(data.length(),pos+30)));}
                }
                return labels.toArray(new String[0]);
            },labels->{if(labels.length==0)a.toast("没有找到");else a.choice("匹配章节",labels,i->show(hits.get(i),0,false));});
        });
    }
    void hide(){menu.setVisibility(View.GONE);}
    void toggleMenu(){
        if(menu.getVisibility()==0){hide();return;}stop();menu.removeAllViews();
        LinearLayout controls=a.col();controls.setPadding(dp(12),dp(12),dp(12),dp(12));controls.setBackground(a.pill(BG,22));controls.setClickable(true);
        LinearLayout top=a.row();top.addView(a.button("书架",false,this::exit));a.flex(top,a.title("  "+str(book,"name"),16));top.addView(a.button("设置",true,()->{hide();a.settings();}));controls.addView(top);
        if(index>=0){
            SeekBar bar=new SeekBar(a);bar.setMax(1000);bar.setProgress((int)(1000*fraction()));bar.setContentDescription("本章进度");
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
                public void onProgressChanged(SeekBar b,int p,boolean user){if(user)scroll.scrollTo(0,(int)(p/1000.0*max()));}
            });a.add(controls,bar,12);
            LinearLayout row=a.row();a.flex(row,a.button("上一章",false,()->show(index-1,0,false)));a.flex(row,a.button("目录",false,this::directory));a.flex(row,a.button("下一章",false,()->show(index+1,0,false)));a.add(controls,row,9);
            row=a.row();a.flex(row,a.button("书签",false,this::bookmarks));a.flex(row,a.button("查找",false,this::search));a.flex(row,a.button("自动阅读",false,this::autoRead));a.add(controls,row,8);
            row=a.row();a.flex(row,a.button("朗读",true,this::speak));a.flex(row,a.button("日 / 夜",false,()->{int theme=p("paper",0);if(theme!=3)a.put("day",theme);a.put("paper",theme==3?p("day",0):3);hide();restyle();}));
            if(book.has("source")){a.flex(row,a.button("缓存",false,()->a.cache(book)));a.flex(row,a.button("换源",false,()->a.swap(book)));}
            a.add(controls,row,8);
        }
        ScrollView sc=new ScrollView(a);sc.addView(controls);menu.addView(sc,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));menu.setVisibility(0);
    }
    float remainder;
    final Runnable tick=new Runnable(){public void run(){
        if(!auto||dead)return;
        if(!loading&&laidOut){
            if(scroll.getScrollY()>=max())show(index+1,0,true);
            else{remainder+=dp(p("auto",32))*.032f;scroll.scrollBy(0,(int)remainder);remainder-=(int)remainder;}
        }
        if(auto)a.main.postDelayed(this,32);
    }};
    void autoRead(){hide();stop();auto=true;scroll.setKeepScreenOn(true);a.main.post(tick);a.toast("点击中央停止");}
    void speak(){
        hide();stop();talking=true;scroll.setKeepScreenOn(true);
        Layout layout=body.getLayout();if(layout==null){stop();return;}
        spoken=layout.getLineStart(layout.getLineForVertical(scroll.getScrollY()));
        if(ready){speakNext();return;}
        if(voice!=null)voice.shutdown();
        voice=new TextToSpeech(a,status->a.main.post(()->{
            if(dead)return;
            if(status!=TextToSpeech.SUCCESS){ttsError();return;}
            ready=true;int language=voice.setLanguage(Locale.SIMPLIFIED_CHINESE);
            if(language<0){ready=false;ttsError();return;}
            voice.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                public void onStart(String id){}
                public void onDone(String id){a.main.post(()->{if(id.equals(""+speechRun)&&talking)speakNext();});}
                public void onError(String id){a.main.post(()->{if(id.equals(""+speechRun))ttsError();});}
            });
            if(talking)speakNext();
        }));
    }
    void ttsError(){stop();a.toast("请先在系统设置中安装可用的朗读引擎和语音包");}
    void speakNext(){
        if(dead||!talking)return;
        String s=body.getText().toString();while(spoken<s.length()&&Character.isWhitespace(s.charAt(spoken)))spoken++;
        if(spoken>=s.length()){show(index+1,0,true);return;}
        int end=spoken+1;while(end<s.length()&&end-spoken<160&&"。！？\n!?".indexOf(s.charAt(end-1))<0)end++;
        Layout layout=body.getLayout();if(layout!=null)scroll.smoothScrollTo(0,layout.getLineTop(layout.getLineForOffset(spoken)));
        voice.setSpeechRate(p("rate",100)/100f);voice.setPitch(p("pitch",100)/100f);
        String chunk=s.substring(spoken,end);spoken=end;
        if(voice.speak(chunk,TextToSpeech.QUEUE_FLUSH,null,""+(++speechRun))==TextToSpeech.ERROR)ttsError();
    }
    void stop(){auto=talking=false;speechRun++;a.main.removeCallbacks(tick);scroll.setKeepScreenOn(false);if(voice!=null)voice.stop();}
    void dispose(){savePlace();dead=true;stop();if(voice!=null)voice.shutdown();a.main.removeCallbacks(persist);}
    void exit(){
        dispose();a.reader=null;Window w=a.getWindow();w.clearFlags(128);WindowManager.LayoutParams lp=w.getAttributes();lp.screenBrightness=-1;w.setAttributes(lp);
        w.getInsetsController().setSystemBarsAppearance(24,24);a.books();
    }
}
