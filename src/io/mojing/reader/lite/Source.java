package io.mojing.reader.lite;

import static io.mojing.reader.lite.Library.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.select.Elements;

/** Declarative rules only. No JavaScript, WebView or user supplied Java calls. */
final class Source {
    final JSONObject src;
    final String base;
    Source(JSONObject s){src=s;base=str(s,"bookSourceUrl").split("#",2)[0];}
    static URL http(String url)throws IOException {
        URL u=new URL(url);
        if(!(u.getProtocol().equals("https")||u.getProtocol().equals("http"))||u.getUserInfo()!=null||u.getHost().isEmpty())throw new IOException("仅支持 HTTP(S) 地址");
        return u;
    }
    static InputStream request(String url,String body,String charset,String ref)throws Exception{
        URL u=http(url);
        for(int redirect=0;redirect<6;redirect++){
            HttpURLConnection c=(HttpURLConnection)u.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(9000);c.setReadTimeout(17000);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/122.0.0.0 Mobile Safari/537.36");
            if(!ref.isEmpty()&&u.getHost().equalsIgnoreCase(http(ref).getHost()))c.setRequestProperty("Referer",ref);
            try{
                if(body!=null){
                    c.setDoOutput(true);c.setRequestMethod("POST");c.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset="+charset);
                    try(OutputStream out=c.getOutputStream()){out.write(body.getBytes(charset));}
                }
                int status=c.getResponseCode();
                if(status>=300&&status<=399&&c.getHeaderField("Location")!=null){
                    URL next=http(new URL(u,c.getHeaderField("Location")).toString());
                    if(u.getProtocol().equals("https")&&!next.getProtocol().equals("https"))throw new IOException("拒绝不安全跳转");
                    u=next;if(status!=307&&status!=308)body=null;
                    c.disconnect();continue;
                }
                if(status<200||status>=300)throw new IOException("HTTP "+status);
                return new FilterInputStream(c.getInputStream()){
                    @Override public void close()throws IOException{try{super.close();}finally{c.disconnect();}}
                };
            }catch(Exception ex){c.disconnect();throw ex;}
        }
        throw new IOException("跳转次数过多");
    }
    static String abs(String base,String path)throws IOException{
        if(path.isEmpty())return "";
        return http(new URL(http(base),path).toString()).toString();
    }
    static String replace(String v,String[] rule){
        if(rule.length<2||rule[1].isEmpty())return v.trim();
        String sub=rule.length>2?rule[2]:"";
        if(rule.length>3){
            Matcher m=Pattern.compile(rule[1]).matcher(v);
            if(!m.find())return "";
            StringBuffer s=new StringBuffer();m.appendReplacement(s,sub);
            return s.substring(m.start()).trim();
        }
        return v.replaceAll(rule[1],sub).trim();
    }
    static final Pattern INDEX=Pattern.compile("^(.*?)(?:\\.(-?\\d+)|!(-?\\d+(?::-?\\d+)*))$");
    static Elements select(Element root,String query){
        if(query.isEmpty())return new Elements(root);
        for(String branch:query.split("\\|\\|")){
            Elements current=new Elements(root);
            if(branch.startsWith("//"))return root.selectXpath(branch);
            for(String step:branch.replaceFirst("(?i)^@?css:","").split("@")){
                if(step.isEmpty())continue;
                Elements next=new Elements();
                Matcher m=INDEX.matcher(step);
                boolean indexed=m.matches();
                String css=indexed?m.group(1):step;
                if(css.startsWith("class."))css="."+css.substring(6).replace(" ",".");
                else if(css.startsWith("id."))css="#"+css.substring(3);
                else if(css.startsWith("tag."))css=css.substring(4);
                else if(css.startsWith("text."))css=":containsOwn("+css.substring(5)+")";
                for(Element el:current){
                    Elements found=el.select(css);
                    if(!indexed)next.addAll(found);
                    else{
                        boolean positive=m.group(2)!=null;
                        Set<Integer> indexes=new HashSet<>();
                        for(String token:m.group(positive?2:3).split(":")){
                            int i=Integer.parseInt(token);indexes.add(i<0?found.size()+i:i);
                        }
                        for(int i=0;i<found.size();i++)if(indexes.contains(i)==positive)next.add(found.get(i));
                    }
                }
                current=next;
            }
            if(!current.isEmpty())return current;
        }
        return new Elements();
    }
    static String field(Element el,String rule){
        if(rule.isEmpty())return "";
        if(rule.contains("<js>"))throw new IllegalArgumentException("需要脚本规则");
        rule=rule.split("@js:",2)[0];
        for(String choice:rule.split("\\|\\|")){
            String[] parts=choice.split("##",-1);
            String key=parts[0];int at=key.lastIndexOf('@');
            String attr=key.substring(at+1);
            if(at<0&&!attr.matches("text|textNodes|ownText|html|all|href|src|title|alt|content|value|data-src")&&!key.isEmpty()){
                at=key.length();attr="text";
            }
            Elements rows=select(el,at<0?"":key.substring(0,at));
            StringJoiner join=new StringJoiner("\n");
            for(Element row:rows){
                String v;
                switch(attr){
                    case "":case "all":v=row.outerHtml();break;
                    case "html": v=bodyText(row);break;
                    case "textNodes":StringJoiner nodes=new StringJoiner("\n");for(TextNode node:row.textNodes())nodes.add(node.text().trim());v=nodes.toString();break;
                    case "ownText":v=row.ownText();break;
                    case "text":v=row.text();break;
                    default:v=row.attr(attr);
                }
                if(!v.trim().isEmpty()){join.add(v);if(attr.equals("href")||attr.equals("src"))break;}
            }
            String result=replace(join.toString(),parts);
            if(!result.isEmpty())return result;
        }
        return "";
    }
    static Object jsonValue(Object data,String key){
        Object value=data;
        for(String k:key.replaceFirst("^\\$?\\.+","").replace("[*]","").split("\\.")){
            if(k.isEmpty())continue;
            if(value instanceof JSONObject)value=((JSONObject)value).opt(k);
            else if(value instanceof JSONArray&&k.matches("\\d+"))value=((JSONArray)value).opt(Integer.parseInt(k));
            else return null;
        }
        return value;
    }
    static String value(Object row,JSONObject rule,String key){
        String spec=str(rule,key);
        if(spec.isEmpty())return "";
        if(row instanceof Element)return field((Element)row,spec);
        String[] parts=spec.split("##",-1);Object raw=jsonValue(row,parts[0]);
        return raw==null?"":replace(raw.toString(),parts);
    }
    static String template(String v,String key,int page){return v.replace("{{key}}",key).replace("{{page}}",String.valueOf(page)).replace("{{page-1}}",String.valueOf(page-1));}
    Object page(String url,String body,String charset)throws Exception{
        byte[] data=bytes(request(url,body,charset==null?"UTF-8":charset,base),5*MB);
        if(data.length==0)throw new IOException("空响应");
        String txt=new String(data,charset==null?"UTF-8":charset).trim();
        if(txt.startsWith("{")||txt.startsWith("["))return new JSONTokener(txt).nextValue();
        if(charset==null&&txt.contains("\ufffd"))charset="GB18030";
        return Jsoup.parse(new ByteArrayInputStream(data),charset,url);
    }
    static List<Object> rows(Object page,String path)throws Exception{
        List<Object> items=new ArrayList<>();
        if(page instanceof Element)items.addAll(select((Element)page,path));
        else{
            Object a=jsonValue(page,path);
            if(a instanceof JSONArray)for(int j=0;j<((JSONArray)a).length();j++)items.add(((JSONArray)a).get(j));
        }
        return items;
    }
    List<JSONObject> search(String term,int number)throws Exception{
        String[] spec=str(src,"searchUrl").split(",(?=\\s*\\{)",2);
        JSONObject opts=spec.length==1?new JSONObject():new JSONObject(spec[1]);
        String cs=str(opts,"charset").replace("\"","");
        String key=URLEncoder.encode(term,cs.isEmpty()?"UTF-8":cs);
        String url=abs(base,template(spec[0],key,number));
        String body="post".equalsIgnoreCase(str(opts,"method"))?template(str(opts,"body"),key,number):null;
        JSONObject rules=src.getJSONObject("ruleSearch");
        List<JSONObject> results=new ArrayList<>();
        for(Object row:rows(page(url,body,cs.isEmpty()?null:cs),str(rules,"bookList"))){
            String name=value(row,rules,"name"),link=value(row,rules,"bookUrl");
            if(name.isEmpty()||link.isEmpty())continue;
            try{
                JSONObject book=obj("id",UUID.randomUUID().toString(),"name",name,"author",value(row,rules,"author"),"kind","在线",
                    "url",abs(url,link),"source",str(src,"bookSourceUrl"),"sourceName",str(src,"bookSourceName"));
                try{set(book,"image",abs(url,value(row,rules,"coverUrl")));}catch(Exception ignored){}
                results.add(book);
            }catch(IOException ignored){}
            if(results.size()>=60)break;
        }
        return results;
    }
    JSONArray catalogue(JSONObject book)throws Exception{
        String url=str(book,"url");Object p=page(url,null,null);
        JSONObject info=src.optJSONObject("ruleBookInfo");
        if(info!=null&&!str(info,"tocUrl").isEmpty()){
            String link=value(p,info,"tocUrl");
            if(!link.isEmpty()){url=abs(url,link);p=page(url,null,null);}
        }
        JSONObject rules=src.getJSONObject("ruleToc");String path=str(rules,"chapterList");
        boolean rev=path.startsWith("-");if(rev)path=path.substring(1);
        List<JSONObject> list=new ArrayList<>();
        Set<String> seen=new HashSet<>(),pages=new HashSet<>();
        for(int i=0;i<30&&pages.add(url);i++){
            for(Object row:rows(p,path)){
                String name=value(row,rules,"chapterName"),link=value(row,rules,"chapterUrl");
                if(link.isEmpty()||name.isEmpty()||link.startsWith("javascript:"))continue;
                String u=abs(url,link);
                if(seen.add(u))list.add(obj("title",name,"url",u));
            }
            String next=value(p,rules,"nextTocUrl");
            if(next.isEmpty())break;
            url=abs(url,next);if(pages.contains(url))break;
            p=page(url,null,null);
        }
        if(list.isEmpty())throw new IOException("未解析到目录，请检查书源规则或换源");
        if(rev)Collections.reverse(list);
        return new JSONArray(list);
    }
    String content(String url)throws Exception{
        JSONObject rules=src.getJSONObject("ruleContent");
        StringBuilder out=new StringBuilder();Set<String> seen=new HashSet<>();
        for(int i=0;i<12&&seen.add(url);i++){
            Object p=page(url,null,null);String text=value(p,rules,"content");
            if(text.isEmpty())throw new IOException("正文为空或需要脚本、登录，请换源");
            out.append(text).append('\n');
            if(out.length()>MB)throw new IOException("单章过长");
            String next=value(p,rules,"nextContentUrl");
            if(next.isEmpty())break;
            url=abs(url,next);
        }
        return out.toString().trim();
    }
}
