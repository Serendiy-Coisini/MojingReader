package io.mojing.reader.lite;

import android.net.Uri;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.parser.Parser;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

final class Library {
    static final int MB=1000000;
    static JSONObject obj(Object... kv){
        JSONObject o=new JSONObject();
        try{for(int i=0;i<kv.length;i+=2)o.put((String)kv[i],kv[i+1]);}
        catch(JSONException e){throw new IllegalArgumentException(e);}
        return o;
    }
    static void set(JSONObject o,String k,Object v){try{o.put(k,v);}catch(JSONException e){throw new IllegalArgumentException(e);}}
    static String str(JSONObject j,String key){return j.optString(key,"").trim();}
    static byte[] bytes(InputStream in,int limit)throws IOException{
        try(InputStream src=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            copy(src,out,limit);return out.toByteArray();
        }
    }
    static void copy(InputStream in,OutputStream out,long limit)throws IOException{
        byte[] b=new byte[32768];int n;
        while((n=in.read(b))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("已取消");
            if((limit-=n)<0)throw new IOException("文件过大");
            out.write(b,0,n);
        }
    }
    static void write(File f,byte[] data)throws IOException{
        File tmp=File.createTempFile("new",".tmp",f.getParentFile());
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(data);out.getFD().sync();}
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{tmp.delete();}
    }
    static void save(File f,Object data)throws IOException{write(f,data.toString().getBytes(StandardCharsets.UTF_8));}
    static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    static JSONArray array(File f)throws Exception{return f.exists()?new JSONArray(read(f)):new JSONArray();}
    static void remove(File f){
        File[] files=f.listFiles();if(files!=null)for(File sub:files)remove(sub);f.delete();
    }
    static File part(File dir,int index){return new File(dir,index+".txt");}
    static final Pattern HEADING=Pattern.compile("^(?:第[零〇一二三四五六七八九十百千万两0-9０-９]{1,12}[章节回卷部篇集幕]|卷[一二三四五六七八九十0-9]+|序章|前言|尾声|后记|番外|chapter\\s+\\d+).*",Pattern.CASE_INSENSITIVE);
    final File dir;
    final JSONArray toc=new JSONArray();
    String name,author="";
    Library(File dir,String file){this.dir=dir;this.name=file.replaceFirst("(?i)\\.(txt|epub)$","");}
    void add(String title,String body)throws Exception{
        body=body.trim();
        int p=0,seq=1;
        while(p<body.length()){
            int end=Math.min(p+30000,body.length());
            if(end<body.length()){
                int cut=body.lastIndexOf('\n',end-1);
                if(cut>p+16000)end=cut+1;
                if(Character.isHighSurrogate(body.charAt(end-1)))end--;
            }
            if(toc.length()>=30000)throw new IOException("章节数超过限制");
            save(part(dir,toc.length()),body.substring(p,end));
            toc.put(obj("title",title+(seq>1?" · "+seq:"")));
            p=end;seq++;
        }
    }
    void txt(File src)throws Exception{
        byte[] prefix=new byte[65536];int n;
        try(InputStream in=new FileInputStream(src)){n=in.read(prefix);}
        if(n<1)throw new IOException("空文件");
        if(!(n>1&&((prefix[0]==-1&&prefix[1]==-2)||(prefix[0]==-2&&prefix[1]==-1))))
            for(int i=0;i<n;i++)if(prefix[i]==0)throw new IOException("请使用 TXT 或 EPUB 文件");
        Charset charset=StandardCharsets.UTF_8;
        if(n>=2&&((prefix[0]==-1&&prefix[1]==-2)||(prefix[0]==-2&&prefix[1]==-1)))charset=StandardCharsets.UTF_16;
        else if(charset.newDecoder().decode(java.nio.ByteBuffer.wrap(prefix,0,n),java.nio.CharBuffer.allocate(n),false).isError())charset=Charset.forName("GB18030");
        try(BufferedReader lines=new BufferedReader(new InputStreamReader(new FileInputStream(src),charset))){
            String line,title="正文";StringBuilder b=new StringBuilder();
            while((line=lines.readLine())!=null){
                String t=line.replace("\ufeff","").replaceFirst("^[\\s　]+","").trim();
                if(t.isEmpty())continue;
                boolean heading=t.length()<85&&HEADING.matcher(t).matches();
                if(heading||b.length()>30000){
                    add(title,b.toString());b.setLength(0);
                    if(heading){title=t;continue;}
                }
                b.append(t).append('\n');
            }
            add(title,b.toString());
        }
    }
    static String relative(String base,String href){
        String path=Uri.decode(href.split("#",-1)[0]);
        return Paths.get(base).resolveSibling(path).normalize().toString().replace('\\','/');
    }
    long budget=128L*MB;
    byte[] entry(ZipFile zip,String key,int max)throws IOException{
        ZipEntry e=zip.getEntry(key);
        if(e==null)throw new IOException("EPUB 缺少 "+key);
        byte[] data=bytes(zip.getInputStream(e),(int)Math.min(max,budget));
        budget-=data.length;return data;
    }
    Document xml(ZipFile z,String path)throws Exception{
        return Jsoup.parse(new ByteArrayInputStream(entry(z,path,5*MB)),null,"",Parser.xmlParser());
    }
    static String bodyText(Element e){
        Element clone=e.clone();clone.select("script,style,noscript,nav").remove();
        clone.select("br").after("\\n");clone.select("p,div,h1,h2,h3,li,section").after("\\n");
        return clone.text().replace("\\n","\n").replaceAll(" *\n[ \n]*","\n").trim();
    }
    void epub(File src)throws Exception{
        try(ZipFile z=new ZipFile(src)){
            if(z.size()>40000)throw new IOException("EPUB 条目过多");
            String opf=xml(z,"META-INF/container.xml").select("rootfile").attr("full-path");
            Document doc=xml(z,opf);
            String title=doc.select("metadata > *|title, metadata > title").text();
            if(!title.isEmpty())name=title;
            author=doc.select("metadata > *|creator, metadata > creator").text();
            String cover=doc.select("meta[name=cover]").attr("content");
            Map<String,String> paths=new HashMap<>();
            for(Element e:doc.select("manifest > item")){
                String key=e.attr("id"),path=relative(opf,e.attr("href"));paths.put(key,path);
                if(e.attr("properties").contains("cover-image")||(!cover.isEmpty()&&cover.equals(key))){
                    try{write(new File(dir,"cover"),entry(z,path,6*MB));}catch(IOException ignored){}
                }
            }
            for(Element ref:doc.select("spine > itemref")){
                String path=paths.get(ref.attr("idref"));
                if(path==null)continue;
                Document page=Jsoup.parse(new ByteArrayInputStream(entry(z,path,8*MB)),null,"");
                Element h=page.selectFirst("h1,h2,h3,h4");String t=h==null?page.title():h.text();
                if(h!=null)h.remove();
                String text=bodyText(page.body());
                if(!text.isEmpty())add(t.isEmpty()?"第 "+(toc.length()+1)+" 节":t,text);
            }
        }
    }
    JSONObject parse(File src)throws Exception{
        int a,b;try(InputStream in=new FileInputStream(src)){a=in.read();b=in.read();}
        boolean zipped=a==80&&b==75;
        if(zipped)epub(src);else txt(src);
        if(toc.length()==0)throw new IOException("没有可读正文，请使用未加密的文本电子书");
        save(new File(dir,"toc"),toc);
        return obj("id",dir.getName(),"name",name,"author",author,"kind",zipped?"EPUB":"TXT","count",toc.length());
    }
}
