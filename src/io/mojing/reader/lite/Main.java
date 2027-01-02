package io.mojing.reader.lite;

import static io.mojing.reader.lite.Library.*;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.*;
import android.text.style.*;
import android.speech.tts.*;
import android.util.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import org.json.*;

public class Main extends Activity {
    static final int INK=0xff202c29,MUTED=0xff5b706a,ACCENT=0xff216b5d,MINT=0xffdeeee6,BG=0xfff4f6f2,WHITE=0xffffffff;
    static final String REPO="https://github.com/Serendiy-Coisini/MojingReader";
    static final String PRESETS=REPO+"/releases/download/v0.3/MojingReader-Lite-Text-28.json";
    final ExecutorService io=Executors.newFixedThreadPool(5);
    final Handler main=new Handler(Looper.getMainLooper());
    final LruCache<String,Bitmap> pictures=new LruCache<>(18);
    SharedPreferences prefs; File home;
    JSONArray shelf,sources;
    LinearLayout screen,content;
    View decor;
    String page="shelf",filter="",searchTerm="";
    int selected,task,insetTop,insetBottom;volatile int query;
    JSONObject current,replacing; JSONArray chapters;
    Future<?> cacheJob;volatile String cacheMessage="";
    Reader reader;
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    int pref(String k,int def){return prefs.getInt(k,def);}
    void put(String k,int value){prefs.edit().putInt(k,value).apply();}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    String err(Exception e){return e.getMessage()==null?"操作未完成，请重试":e.getMessage();}
    LinearLayout col(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout row(){LinearLayout v=col();v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    GradientDrawable pill(int c,int r){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(r));return g;}
    TextView text(String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);return t;
    }
    TextView title(String s,int size){TextView t=text(s,size,INK);t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    TextView button(String s,boolean solid,Runnable run){
        TextView t=text(s,14,solid?WHITE:ACCENT);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(46));t.setMinWidth(dp(48));
        t.setPadding(dp(12),dp(6),dp(12),dp(6));t.setBackground(pill(solid?ACCENT:MINT,23));t.setOnClickListener(v->run.run());return t;
    }
    void add(LinearLayout box,View child,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);box.addView(child,lp);
    }
    void flex(LinearLayout box,View child){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(3),0,dp(3),0);box.addView(child,p);}
    void fill(LinearLayout box,View child){box.addView(child,new LinearLayout.LayoutParams(-1,0,1));}
    View item(String name,String note,Runnable action){
        LinearLayout v=col();v.setPadding(dp(16),dp(14),dp(16),dp(14));v.setBackground(pill(WHITE,21));
        TextView t=title(name,16);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);v.addView(t);
        if(!note.isEmpty()){TextView sub=text(note,13,MUTED);sub.setMaxLines(3);add(v,sub,5);}
        v.setOnClickListener(x->action.run());return v;
    }
    LinearLayout scroll(){
        LinearLayout body=col();ScrollView s=new ScrollView(this);s.setVerticalScrollBarEnabled(false);s.addView(body);fill(content,s);return body;
    }
    void shell(String key,String title,String label,Runnable action){
        query++;task++;page=key;
        screen=col();screen.setBackgroundColor(BG);screen.setPadding(dp(16),insetTop+dp(12),dp(16),insetBottom+dp(8));
        LinearLayout top=row();flex(top,title(title,26));if(label!=null)top.addView(button(label,false,action));screen.addView(top);
        content=col();content.setPadding(0,dp(12),0,dp(10));fill(screen,content);
        LinearLayout bottom=row();bottom.setBackground(pill(WHITE,28));bottom.setPadding(dp(4),dp(4),dp(4),dp(4));
        String[] labels={"书架","找书","书源","我的"},keys={"shelf","find","source","me"};
        for(int i=0;i<4;i++){int n=i;TextView t=button(labels[i],key.equals(keys[i]),()->tab(n));if(!key.equals(keys[i]))t.setBackground(null);flex(bottom,t);}
        screen.addView(bottom);setContentView(screen);
    }
    void tab(int n){replacing=null;switch(n){case 0:books();break;case 1:find("");break;case 2:sourcePage();break;default:me();}}
    void choice(String title,String[] labels,IntConsumer run){new AlertDialog.Builder(this).setTitle(title).setItems(labels,(d,i)->run.accept(i)).setNegativeButton("取消",null).show();}
    void confirm(String title,String message,Runnable run){new AlertDialog.Builder(this).setTitle(title).setMessage(message).setNegativeButton("取消",null).setPositiveButton("确定",(d,i)->run.run()).show();}
    void input(String title,String value,Consumer<String> action){
        EditText ed=new EditText(this);ed.setText(value);ed.setSingleLine(true);ed.selectAll();
        new AlertDialog.Builder(this).setTitle(title).setView(ed).setPositiveButton("确定",(d,i)->action.accept(ed.getText().toString().trim())).setNegativeButton("取消",null).show();
    }
    File folder(JSONObject b){return new File(home,str(b,"id"));}
    int idx(JSONObject b){for(int i=0;i<shelf.length();i++)if(str(shelf.optJSONObject(i),"id").equals(str(b,"id")))return i;return -1;}
    int chapter(JSONObject b){return b.optInt("at",0);}
    void persist(){try{save(new File(home,"library.json"),shelf);}catch(Exception e){toast("书架保存失败");}}
    void persistSources(){try{save(new File(home,"sources.json"),sources);}catch(Exception e){toast("书源保存失败");}}
    String progress(JSONObject b){return (b.has("source")?str(b,"sourceName"):str(b,"kind"))+"  ·  第 "+(chapter(b)+1)+" / "+b.optInt("count")+" 章";}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);prefs=getSharedPreferences("lite",MODE_PRIVATE);home=getFilesDir();
        try{shelf=array(new File(home,"library.json"));sources=array(new File(home,"sources.json"));}
        catch(Exception e){new AlertDialog.Builder(this).setMessage("本机数据异常，已停止写入，请保留数据。").setCancelable(false).setPositiveButton("退出",(d,i)->finish()).show();return;}
        selected=pref("selected",0);decor=getWindow().getDecorView();
        getWindow().setDecorFitsSystemWindows(false);
        decor.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            insetTop=bars.top;insetBottom=bars.bottom;
            if(reader!=null)reader.insets();else if(screen!=null)screen.setPadding(dp(16)+bars.left,dp(12)+bars.top,dp(16)+bars.right,dp(8)+bars.bottom);
            return insets;
        });
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::onBackPressed);
        books();if(state==null)incoming(getIntent());else if(state.containsKey("read")){int i=state.getInt("read");if(i>=0&&i<shelf.length())open(shelf.optJSONObject(i));}
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);if(reader!=null)reader.exit();incoming(i);}
    @Override protected void onSaveInstanceState(Bundle b){if(reader!=null){reader.savePlace();b.putInt("read",idx(current));}super.onSaveInstanceState(b);}
    @Override protected void onPause(){if(reader!=null){reader.savePlace();reader.stop();}super.onPause();}
    @Override protected void onDestroy(){if(reader!=null)reader.dispose();io.shutdownNow();super.onDestroy();}
    @Override public void onBackPressed(){if(reader!=null){if(reader.menu.getVisibility()==View.VISIBLE)reader.hide();else reader.exit();}else if(!page.equals("shelf")||!filter.isEmpty()){filter="";books();}else moveTaskToBack(true);}
    void incoming(Intent i){
        Uri u=i.getData();
        if(Intent.ACTION_SEND.equals(i.getAction())){
            u=i.getParcelableExtra(Intent.EXTRA_STREAM);
            if(u==null){String val=i.getStringExtra(Intent.EXTRA_TEXT);if(val!=null)accept(val.trim());return;}
        }
        if(u==null)return;
        if(u.isHierarchical()&&"mojinglite".equals(u.getScheme())&&"import".equals(u.getHost())){
            String url=u.getQueryParameter("url");if(url!=null&&url.startsWith("https://"))confirm("导入书源",url,()->cloud(url,true));else toast("需要 HTTPS 书源地址");
        }else if("content".equals(u.getScheme())&&u.getAuthority()!=null){Uri shared=u;confirm("导入共享文件",u.getLastPathSegment(),()->importFile(shared,1));}
    }
    void picker(int code){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        if(code==1)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        startActivityForResult(i,code);
    }
    void export(){startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE,"墨境书源.json"),7);}
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);if(result!=RESULT_OK||data==null)return;
        if(data.getClipData()!=null&&code==1){for(int i=0;i<data.getClipData().getItemCount();i++)importFile(data.getClipData().getItemAt(i).getUri(),code);}
        else if(data.getData()!=null)importFile(data.getData(),code);
    }
    void importFile(Uri u,int code){
        if(!"content".equals(u.getScheme()))return;
        if(code==7){try(OutputStream out=getContentResolver().openOutputStream(u)){out.write(sources.toString(2).getBytes("UTF-8"));toast("书源已导出");}catch(Exception e){toast(err(e));}return;}
        io.execute(()->{
            try{
                String label="本地书籍";
                try(android.database.Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())label=c.getString(0);}
                try(InputStream in=getContentResolver().openInputStream(u)){
                    if(code==5){String style=new String(bytes(in,MB),"UTF-8");main.post(()->Styles.apply(this,style));return;}
                    if(code==3||code==4){
                        String name=code==3?"font":"paper";File tmp=File.createTempFile("imp","tmp",home);
                        try{
                            write(tmp,bytes(in,40*MB));
                            if(code==3){if(Typeface.createFromFile(tmp)==null)throw new IOException("无效字体");}
                            else if(decode(tmp,1200)==null)throw new IOException("无效图片");
                            if(!tmp.renameTo(new File(home,name)))throw new IOException("文件写入失败");
                        }finally{tmp.delete();}
                        main.post(()->{put(name,code==3?2:4);if(reader!=null)reader.restyle();toast("已导入");});
                    }else ingest(in,label,code==2||label.toLowerCase(Locale.ROOT).endsWith(".json"));
                }
            }catch(Exception e){main.post(()->toast(err(e)));}
        });
    }
    void ingest(InputStream in,String label,boolean json)throws Exception{
        if(json){
            String data=new String(bytes(in,6*MB),"UTF-8");main.post(()->parseSources(data));return;
        }
        File raw=File.createTempFile("book","tmp",getCacheDir());
        File dir=new File(home,UUID.randomUUID().toString());
        try{
            try(OutputStream out=new FileOutputStream(raw)){copy(in,out,120L*MB);}
            if(!dir.mkdir())throw new IOException("存储不足");
            JSONObject b=new Library(dir,label).parse(raw);
            main.post(()->{shelf.put(b);persist();selected=shelf.length()-1;filter="";if(reader==null)books();toast("已导入 "+str(b,"name"));});
        }catch(Exception e){remove(dir);throw e;}finally{raw.delete();}
    }
    void accept(String value){if(value.startsWith("[")||value.startsWith("{"))parseSources(value);else cloud(value,true);}
    void cloud(String url,boolean json){
        toast("正在连接…");
        io.execute(()->{try(InputStream in=Source.request(url,null,null,"")){
            String path=Uri.parse(url).getLastPathSegment();ingest(in,path==null?"云端书籍":path,json);
        }catch(Exception e){main.post(()->toast("下载失败 · "+err(e)));}});
    }
    void imports(){choice("添加书籍",new String[]{"本地或云盘文件 · TXT / EPUB","云端导入 · 电子书直链","从书源搜索","WebDAV 云端书库"},i->{if(i==0)picker(1);else if(i==1)input("TXT / EPUB 下载地址","https://",v->cloud(v,false));else if(i==2)find("");else Dav.login(this);});}
    void books(){
        rail=null;replacing=null;
        shell("shelf","书架","＋ 导入",this::imports);
        List<JSONObject> list=new ArrayList<>();
        for(int i=0;i<shelf.length();i++){JSONObject b=shelf.optJSONObject(i);if((str(b,"name")+str(b,"author")).contains(filter))list.add(b);}
        LinearLayout tools=row();String[] layouts={"立体","网格","列表"};int mode=pref("layout",0);
        for(int i=0;i<3;i++){int j=i;flex(tools,button(layouts[i],mode==i,()->{put("layout",j);books();}));}
        flex(tools,button(filter.isEmpty()?"筛选":"清除",false,()->{if(!filter.isEmpty()){filter="";books();}else input("书名或作者","",s->{filter=s;books();});}));
        content.addView(tools);add(content,text("  "+(filter.isEmpty()?"全部书籍":filter)+"    /    "+list.size()+" 本",13,MUTED),12);
        if(list.isEmpty()){
            LinearLayout empty=col();empty.setGravity(Gravity.CENTER);fill(content,empty);
            empty.addView(title(filter.isEmpty()?"从第一本书开始":"未找到匹配书籍",21));
            if(filter.isEmpty()){add(empty,item("导入电子书","从本地、云盘或下载链接添加",this::imports),24);add(empty,item("导入书源","书源由你选择，支持阅读 JSON 和网址",this::sourcePage),10);}
            return;
        }
        selected=Math.min(selected,list.size()-1);
        if(mode==0){depth(list);return;}
        GridView grid=new GridView(this);grid.setNumColumns(mode==1?3:1);grid.setVerticalSpacing(dp(10));grid.setHorizontalSpacing(dp(8));grid.setPadding(0,dp(10),0,0);
        grid.setAdapter(new BaseAdapter(){
            public int getCount(){return list.size();}
            public Object getItem(int i){return list.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                JSONObject b=list.get(i);LinearLayout tile=mode==1?col():row();tile.setPadding(dp(7),dp(7),dp(7),dp(7));tile.setBackground(pill(WHITE,15));
                ImageView im=new ImageView(Main.this);im.setScaleType(ImageView.ScaleType.CENTER_CROP);im.setBackground(pill(coverColor(b),9));
                Bitmap bm=cover(b);if(bm!=null)im.setImageBitmap(bm);tile.addView(im,new LinearLayout.LayoutParams(mode==1?-1:dp(54),dp(mode==1?128:76)));
                LinearLayout labels=col();labels.setPadding(dp(5),dp(6),dp(4),dp(4));TextView name=title(str(b,"name"),15);name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.END);labels.addView(name);
                TextView info=text(mode==1?str(b,"kind"):progress(b),12,MUTED);add(labels,info,5);if(mode==1)tile.addView(labels);else flex(tile,labels);
                return tile;
            }
        });
        grid.setOnItemClickListener((p,v,i,id)->{selected=i;open(list.get(i));});
        grid.setOnItemLongClickListener((p,v,i,id)->{manage(list.get(i));return true;});
        fill(content,grid);grid.setSelection(selected);
    }
    static Bitmap decode(File f,int size){
        BitmapFactory.Options op=new BitmapFactory.Options();op.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),op);
        if(op.outWidth<1||op.outHeight<1)return null;
        op.inJustDecodeBounds=false;op.inSampleSize=1;
        while(Math.max(op.outWidth,op.outHeight)/op.inSampleSize>size*2)op.inSampleSize*=2;
        return BitmapFactory.decodeFile(f.getPath(),op);
    }
    final Set<String> loading=new HashSet<>();
    Bitmap cover(JSONObject b){
        String id=str(b,"id");Bitmap bm=pictures.get(id);
        File f=new File(folder(b),"cover");
        if(bm==null&&f.isFile()&&loading.add(id))io.execute(()->{
            Bitmap image=decode(f,280);main.post(()->{if(image!=null){pictures.put(id,image);if(page.equals("shelf")){if(rail!=null&&rail.isAttachedToWindow())rail.invalidate();else if(content.getChildAt(2) instanceof GridView)((GridView)content.getChildAt(2)).invalidateViews();}}});
        });
        return bm;
    }
    int coverColor(JSONObject b){int[] colors={0xff385a5a,0xff804538,0xff425473,0xff6c6351,0xff405846};return colors[Math.floorMod(str(b,"name").hashCode(),colors.length)];}
    Shelf rail;
    void depth(List<JSONObject> list){
        TextView name=title("",22),note=text("",14,MUTED),counter=text("",14,INK);
        note.setMaxLines(1);note.setEllipsize(TextUtils.TruncateAt.END);
        Shelf view=new Shelf(this,list,selected);rail=view;
        LinearLayout line=row(),arrows=row(),caption=col();caption.addView(name);add(caption,note,5);flex(line,caption);
        line.addView(button("阅读",true,()->open(list.get(selected))));
        name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        caption.setOnClickListener(v->open(list.get(selected)));caption.setOnLongClickListener(v->{manage(list.get(selected));return true;});
        view.change=i->{selected=i;put("selected",i);JSONObject book=list.get(i);
            name.setText(str(book,"name"));note.setText(progress(book));counter.setText((i+1)+" / "+list.size());};
        view.change.accept(selected);
        if(getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE){
            LinearLayout wide=row();fill(content,wide);wide.addView(view,new LinearLayout.LayoutParams(0,-1,1.5f));flex(wide,line);
        }else{fill(content,view);content.addView(line);}
        flex(arrows,button("管理",false,()->manage(list.get(selected))));
        flex(arrows,button("上一本",false,()->view.go(selected-1)));counter.setGravity(Gravity.CENTER);flex(arrows,counter);
        flex(arrows,button("下一本",false,()->view.go(selected+1)));add(content,arrows,10);
        if(list.size()>20){SeekBar seek=new SeekBar(this);seek.setMax(list.size()-1);seek.setProgress(selected);seek.setContentDescription("快速定位");
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean user){if(user)view.jump(p);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
            IntConsumer update=view.change;view.change=i->{update.accept(i);seek.setProgress(i);};content.addView(seek);}
    }
    void manage(JSONObject b){
        boolean online=b.has("source");
        choice(str(b,"name"),online?new String[]{"继续阅读","目录","缓存全书","换源","刷新目录","重命名","移出书架"}:
                new String[]{"继续阅读","目录","重命名","移出书架"},i->{
            if(!online&&i>=2)i+=3;
            switch(i){
                case 0:open(b);break;
                case 1:open(b,true);break;
                case 2:cache(b);break;
                case 3:swap(b);break;
                case 4:refreshBook(b);break;
                case 5:input("重命名",str(b,"name"),s->{if(!s.isEmpty()){set(b,"name",s);persist();books();}});break;
                case 6:confirm("移出书架","将删除本机副本、书签和缓存，不删除原文件。",()->{
                    if(cacheJob!=null)cacheJob.cancel(true);
                    int at=idx(b);if(at>=0)shelf.remove(at);persist();File dir=folder(b);io.execute(()->remove(dir));books();
                });
            }
        });
    }
    void me(){
        shell("me","我的",null,null);
        LinearLayout body=scroll();
        add(body,title("墨境 Lite",23),8);
        add(body,text(" 0.3   /   Mochi     ·     "+shelf.length()+" 本书",14,MUTED),8);
        add(body,item("阅读偏好","排版、翻页、背景、亮度和自动阅读",this::settings),22);
        add(body,item("导入原版阅读配置","选择 readConfig.json · 字号、间距、边距、颜色及分隔线",()->picker(5)),9);
        add(body,item("WebDAV 云端书库","从 HTTPS 目录导入电子书或书源，不保存密码",()->Dav.login(this)),9);
        add(body,item("导入字体","从设备选择 TTF 或 OTF",()->picker(3)),9);
        add(body,item("导入背景","从设备选择阅读背景",()->picker(4)),9);
        add(body,item("云端导入","使用系统云盘文件选择器或 TXT / EPUB 直链",this::imports),9);
        add(body,item("缓存任务",cacheMessage.isEmpty()?"在书架长按在线小说可缓存全书":cacheMessage,()->{
            if(cacheJob!=null&&!cacheJob.isDone())confirm("停止缓存","已下载的章节会保留",()->{cacheJob.cancel(true);cacheMessage="已暂停，可从书籍管理继续缓存";me();});
            else me();
        }),9);
        add(body,item("关于与开源许可","墨境 Lite · GPL-3.0   /   jsoup · MIT  /  OkHttp、Okio、Kotlin · Apache 2.0",()->{
            try{String license=new String(bytes(getAssets().open("jsoup-LICENSE.txt"),50000),"UTF-8");
                new AlertDialog.Builder(this).setTitle("墨境 Lite").setMessage("基于墨境与 Legado 的资源和阅读规则开发。独立版本，仅在本机存储书籍及阅读设置。联网搜索会将关键词发往已启用的书源。\n\n"+license)
                        .setNeutralButton("Apache 2.0",(x,i)->apacheLicense()).setPositiveButton("源码",(x,i)->startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(REPO+"/tree/lite")))).setNegativeButton("关闭",null).show();
            }catch(Exception e){toast(err(e));}
        }),9);
    }
    void apacheLicense(){
        try{new AlertDialog.Builder(this).setMessage(new String(bytes(getAssets().open("Apache-2.0.txt"),50000),"UTF-8")).show();}catch(Exception ignored){}
    }
    void sourcePage(){
        shell("source","书源","＋ 导入",this::sourceMenu);
        LinearLayout line=row();flex(line,button("墨境书源包",true,this::presets));flex(line,button("粘贴链接",false,()->input("JSON 网址或内容","",this::accept)));
        flex(line,button("导出",false,this::export));content.addView(line);
        add(content,text("  "+sources.length()+" 个书源  ·  点按启停，长按移除",13,MUTED),12);
        LinearLayout body=scroll();
        if(sources.length()==0)add(body,item("书源由你决定","可导入阅读格式 JSON。仅支持声明式文本规则，不执行 JS、登录或网页验证，请只导入可信来源。",this::sourceMenu),14);
        for(int i=0;i<sources.length();i++){
            int index=i;JSONObject src=sources.optJSONObject(i);boolean active=src.optBoolean("enabled",true);
            View card=item((active?"●  ":"○  ")+str(src,"bookSourceName"),str(src,"bookSourceUrl"),()->{
                set(src,"enabled",!active);persistSources();sourcePage();
            });
            card.setOnLongClickListener(v->{confirm("移除书源","不会删除已缓存的正文",()->{sources.remove(index);persistSources();sourcePage();});return true;});
            add(body,card,7);
        }
    }
    void sourceMenu(){choice("导入书源",new String[]{"本地或云盘 JSON 文件","粘贴网址或 JSON","墨境 0.3 文本书源包"},i->{if(i==0)picker(2);else if(i==1)input("书源网址或 JSON","",this::accept);else presets();});}
    void presets(){confirm("获取书源包","从墨境 0.3 发布页读取文本书源。解析后由你决定是否导入。",()->cloud(PRESETS,true));}
    void parseSources(String data){
        if(isFinishing()||isDestroyed())return;
        try{
            if(data.length()>6*MB)throw new IOException("书源文件过大");
            Object value=new JSONTokener(data.replaceFirst("^\ufeff","").trim()).nextValue();
            JSONArray list=value instanceof JSONArray?(JSONArray)value:new JSONArray().put(value);
            Map<String,JSONObject> incoming=new LinkedHashMap<>();
            for(int i=0;i<list.length();i++){
                JSONObject s=list.optJSONObject(i);
                if(s==null||s.optInt("bookSourceType",0)!=0||str(s,"bookSourceName").isEmpty()||str(s,"searchUrl").isEmpty())continue;
                try{Source.http(str(s,"bookSourceUrl"));}catch(Exception ignore){continue;}
                incoming.put(str(s,"bookSourceUrl"),s);
            }
            if(incoming.isEmpty()||incoming.size()>500)throw new IOException("需要 1–500 个可搜索的文本书源");
            StringBuilder preview=new StringBuilder();
            for(JSONObject s:incoming.values())preview.append(str(s,"bookSourceName")).append("  ·  ").append(Uri.parse(str(s,"bookSourceUrl")).getHost()).append('\n');
            confirm("导入 "+incoming.size()+" 条文本书源？","同地址规则将更新，搜索会向选中站点发送关键词。部分站点可能已失效，脚本与登录规则不受支持。\n\n"+preview.substring(0,Math.min(preview.length(),800)),()->{
                Map<String,JSONObject> merged=new LinkedHashMap<>();
                for(int j=0;j<sources.length();j++){JSONObject s=sources.optJSONObject(j);merged.put(str(s,"bookSourceUrl"),s);}
                merged.putAll(incoming);sources=new JSONArray(merged.values());persistSources();sourcePage();
            });
        }catch(Exception e){toast("无法导入，请检查 JSON 文件或地址");}
    }
    JSONObject lookup(JSONObject book){
        for(int i=0;i<sources.length();i++){
            JSONObject s=sources.optJSONObject(i);if(str(s,"bookSourceUrl").equals(str(book,"source")))return s;
        }
        return null;
    }
    void swap(JSONObject b){
        if(reader!=null)reader.exit();replacing=b;find(str(b,"name"));
    }
    void find(String term){
        shell("find",replacing==null?"找书":"换源","书源",this::sourcePage);
        LinearLayout line=row();EditText input=new EditText(this);input.setHint("书名或作者");input.setSingleLine();input.setText(term.isEmpty()?searchTerm:term);
        input.setTextSize(16);input.setPadding(dp(16),0,dp(12),0);input.setMinHeight(dp(48));input.setBackground(pill(WHITE,20));input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        flex(line,input);TextView submit=button("搜索",true,()->{});line.addView(submit);content.addView(line);
        TextView status=text("  在已启用的书源中搜索",13,MUTED);add(content,status,12);
        LinearLayout results=scroll();
        submit.setOnClickListener(v->{
            String k=input.getText().toString().trim();if(k.isEmpty())return;
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(),0);
            searchTerm=k;results.removeAllViews();search(k,1,status,results);
        });
        input.setOnEditorActionListener((v,i,e)->{submit.performClick();return true;});
        if(sources.length()==0)add(results,item("请先导入书源","可从墨境书源包、本地 JSON 或网址导入",this::sourcePage),12);
        else if(!term.isEmpty())submit.performClick();
        else add(results,item("在书架中查找","搜索已导入的本地和在线书籍",()->{filter=input.getText().toString().trim();books();}),16);
    }
    void search(String k,int pageNo,TextView status,LinearLayout results){
        int ticket=++query;
        List<JSONObject> active=new ArrayList<>();
        for(int i=0;i<sources.length();i++){
            JSONObject s=sources.optJSONObject(i);if(s.optBoolean("enabled",true))active.add(s);
        }
        if(active.isEmpty()){status.setText("请先导入或启用书源");return;}
        status.setText("正在搜索 "+active.size()+" 个书源…");
        int[] stats={0,0,0};
        for(JSONObject s:active)io.execute(()->{
            if(query!=ticket)return;
            List<JSONObject> found=new ArrayList<>();boolean failed=false;
            try{found.addAll(new Source(s).search(k,pageNo));}catch(Exception e){failed=true;}
            boolean error=failed;
            main.post(()->{
                if(ticket!=query||isDestroyed())return;
                stats[0]++;if(error)stats[1]++;
                for(JSONObject b:found){
                    if(stats[2]>=120)break;stats[2]++;
                    add(results,item(str(b,"name"),str(b,"author")+"  ·  "+str(b,"sourceName"),()->{
                        String[] opts=replacing!=null?new String[]{"使用此来源，保留原书副本"}:new String[]{"加入书架并阅读","加入书架"};
                        choice(str(b,"name"),opts,i->addOnline(b,i==0));
                    }),8);
                }
                status.setText(stats[0]+" / "+active.size()+" 个来源  ·  "+stats[2]+" 条  ·  "+stats[1]+" 失败");
                if(stats[0]==active.size()){
                    if(stats[2]==0)add(results,text("未找到可读结果。可更换关键词或检查书源是否过期、需要登录或脚本。",15,MUTED),18);
                    else add(results,button("下一页",false,()->{results.removeAllViews();search(k,pageNo+1,status,results);}),12);
                }
            });
        });
    }
    interface Job<T>{T run()throws Exception;}
    <T> void work(String hint,Job<T> job,Consumer<T> done){
        int serial=++task;
        AlertDialog dlg=new AlertDialog.Builder(this).setMessage(hint).setNegativeButton("取消",null).show();
        Future<?> future=io.submit(()->{
            try{T value=job.run();main.post(()->{if(!isDestroyed()){dlg.dismiss();if(serial==task)done.accept(value);}});}
            catch(Exception e){main.post(()->{if(!isDestroyed()){dlg.dismiss();if(serial==task)toast(err(e));}});}
        });
        dlg.setOnCancelListener(v->{task++;future.cancel(true);});
        dlg.getButton(-2).setOnClickListener(v->dlg.cancel());
    }
    void addOnline(JSONObject b,boolean read){
        for(int i=0;i<shelf.length();i++)if(str(shelf.optJSONObject(i),"url").equals(str(b,"url"))){open(shelf.optJSONObject(i));return;}
        JSONObject s=lookup(b);if(s==null){toast("请重新导入书源");return;}
        JSONObject from=replacing;
        work("正在解析目录…",()->new Source(s).catalogue(b),toc->{
            try{
                File dir=folder(b);if(!dir.isDirectory()&&!dir.mkdir())throw new IOException("存储空间不足");
                save(new File(dir,"toc"),toc);set(b,"count",toc.length());
                if(from!=null){
                    int target=Math.min(chapter(from),toc.length()-1);
                    String oldName=str(array(new File(folder(from),"toc")).getJSONObject(chapter(from)),"title");
                    for(int i=0;i<toc.length();i++)if(oldName.equals(str(toc.getJSONObject(i),"title"))){target=i;break;}
                    set(b,"at",target);
                }
                shelf.put(b);selected=shelf.length()-1;persist();filter="";replacing=null;
                if(!str(b,"image").isEmpty())io.execute(()->{try{write(new File(dir,"cover"),bytes(Source.request(str(b,"image"),null,null,str(b,"url")),4*MB));}catch(Exception ignored){}});
                books();if(read)open(b);
            }catch(Exception e){toast(err(e));}
        });
    }
    void refreshBook(JSONObject b){
        JSONObject s=lookup(b);if(s==null){toast("请重新导入书源");return;}
        work("检查新章节…",()->new Source(s).catalogue(b),fresh->{
            try{
                File f=new File(folder(b),"toc");JSONArray prior=array(f);
                for(int i=0;i<prior.length();i++)if(i>=fresh.length()||!str(prior.getJSONObject(i),"url").equals(str(fresh.getJSONObject(i),"url"))){
                    toast("目录顺序已变化，已保留原目录和缓存，请换源");return;}
                save(f,fresh);set(b,"count",fresh.length());persist();books();toast("新增 "+(fresh.length()-prior.length())+" 章");
            }catch(Exception e){toast(err(e));}
        });
    }
    String load(JSONObject book,JSONArray toc,int i,JSONObject src)throws Exception{
        File dest=part(folder(book),i);
        if(dest.isFile())return read(dest);
        if(src==null)throw new IOException("章节未缓存，请恢复书源或换源");
        String text=new Source(src).content(str(toc.getJSONObject(i),"url"));save(dest,text);return text;
    }
    void cache(JSONObject book){
        if(cacheJob!=null&&!cacheJob.isDone()){toast(cacheMessage);return;}
        JSONObject src=lookup(book);if(src==null){toast("请先导入书源");return;}
        confirm("缓存全书","只下载尚未缓存的章节。请保持应用运行，可在「我的」暂停。",()->{
            cacheMessage="准备缓存…";toast(cacheMessage);
            cacheJob=io.submit(()->{
                try{
                    JSONArray toc=array(new File(folder(book),"toc"));
                    for(int i=0;i<toc.length();i++){
                        if(Thread.currentThread().isInterrupted())return;
                        if(part(folder(book),i).isFile())continue;
                        cacheMessage=str(book,"name")+"  "+(i+1)+" / "+toc.length();
                        load(book,toc,i,src);Thread.sleep(900);
                    }
                    cacheMessage="缓存完成 · "+str(book,"name");
                }catch(Exception e){cacheMessage="已暂停 · 可继续缓存";}
                main.post(()->toast(cacheMessage));
            });
        });
    }
    void open(JSONObject b){open(b,false);}
    void open(JSONObject b,boolean directory){
        if(reader!=null){reader.dispose();reader=null;}
        current=b;put("selected",Math.max(0,idx(b)));
        work("正在打开…",()->array(new File(folder(b),"toc")),toc->{
            if(toc.length()==0){toast("目录为空");return;}
            chapters=toc;page="read";query++;reader=new Reader(this);reader.show(chapter(b),b.optDouble("fraction",0),false);
            if(directory)reader.directory();
        });
    }
    void slider(LinearLayout box,String label,String key,int min,int max,int value){
        TextView name=text(label+"     "+pref(key,value),14,INK);add(box,name,11);
        SeekBar seek=new SeekBar(this);seek.setMax(max-min);seek.setProgress(pref(key,value)-min);seek.setContentDescription(label);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean user){if(user){put(key,p+min);name.setText(label+"     "+(p+min));}}
            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });add(box,seek,5);
    }
    void toggle(LinearLayout box,String label,String key,int def){
        Switch v=new Switch(this);v.setText(label);v.setTextColor(INK);v.setChecked(pref(key,def)!=0);v.setMinHeight(dp(46));v.setOnCheckedChangeListener((b,on)->put(key,on?1:0));add(box,v,2);
    }
    void select(LinearLayout box,String key,String[] options){
        LinearLayout line=row();add(box,line,10);
        for(int i=0;i<options.length;i++){
            int j=i;TextView t=button(options[i],pref(key,0)==i,()->{
                if((key.equals("font")&&j==2||key.equals("paper")&&j==4)&&!new File(home,key).exists()){toast("请先导入文件");return;}
                put(key,j);
                for(int k=0;k<line.getChildCount();k++){TextView child=(TextView)line.getChildAt(k);child.setBackground(pill(k==j?ACCENT:MINT,18));child.setTextColor(k==j?WHITE:ACCENT);}
            });t.setTextSize(13);t.setPadding(0,dp(5),0,dp(5));flex(line,t);
        }
    }
    void settings(){
        LinearLayout box=col();box.setBackgroundColor(BG);box.setPadding(dp(16),dp(12),dp(16),dp(20));ScrollView s=new ScrollView(this);s.addView(box);
        box.addView(title("纸张与字体",18));
        select(box,"paper",new String[]{"烟雨青墨","暖白","护眼","夜间","图片"});
        select(box,"font",new String[]{"系统","衬线","自定义"});
        LinearLayout line=row();add(box,line,10);
        AlertDialog dialog=new AlertDialog.Builder(this).setView(s).setPositiveButton("完成",null).create();
        flex(line,button("导入字体",false,()->{dialog.dismiss();picker(3);}));
        flex(line,button("导入图片",false,()->{dialog.dismiss();picker(4);}));
        add(box,button("自定义文字颜色",false,()->input("十六进制色值，留空还原",prefs.getString("ink",""),v->{
            try{if(!v.isEmpty())Color.parseColor(v);prefs.edit().putString("ink",v).apply();}catch(Exception e){toast("请输入 #RRGGBB");}
        })),8);
        slider(box,"背景不透明度 %","opacity",10,100,100);
        slider(box,"亮度 · 0 跟随系统","light",0,100,0);
        slider(box,"字号","size",12,45,23);
        slider(box,"字间距","space",0,20,0);
        slider(box,"行间距","line",0,35,15);
        slider(box,"段间距","para",0,50,15);
        slider(box,"首行缩进","indent",0,4,2);
        toggle(box,"加粗","bold",0);toggle(box,"显示章节标题","heading",1);
        slider(box,"标题大小增量","headSize",0,14,4);
        slider(box,"标题上间距","headTop",0,70,8);slider(box,"标题下间距","headBottom",0,70,18);
        for(String[] pair:new String[][]{{"left","左"},{"right","右"},{"top","上"},{"bottom","下"}})
            slider(box,pair[1]+"边距",pair[0],0,72,16);
        toggle(box,"显示页眉","header",1);toggle(box,"显示页脚","footer",1);
        toggle(box,"页眉分隔线","hline",0);toggle(box,"页脚分隔线","fline",0);
        for(String area:new String[]{"header","footer"})for(String[] side:new String[][]{{"L","左"},{"R","右"},{"T","上"},{"B","下"}})
            slider(box,(area.equals("header")?"页眉":"页脚")+side[1]+"边距",area+side[0],0,42,side[0].matches("L|R")?16:5);
        add(box,title("翻页与朗读",18),14);
        select(box,"animation",new String[]{"滚动","滑动","覆盖","无动画","仿真"});
        slider(box,"翻页时长 ms","duration",80,540,230);
        toggle(box,"音量键翻页","volume",0);toggle(box,"阅读时常亮","awake",0);
        slider(box,"自动阅读速度","auto",5,120,32);
        slider(box,"朗读语速 %","rate",50,220,100);
        slider(box,"朗读音调 %","pitch",50,180,100);
        dialog.setOnDismissListener(x->{if(reader!=null)reader.restyle();});dialog.show();
    }
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(reader!=null&&pref("volume",0)==1&&(key==24||key==25)){reader.turn(key==24?-1:1);return true;}
        return super.onKeyDown(key,e);
    }
}
