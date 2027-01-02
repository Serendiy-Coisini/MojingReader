package io.mojing.reader.lite;

import android.app.AlertDialog;
import android.text.InputType;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.TimeUnit;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import okhttp3.*;

final class Dav {
    static final OkHttpClient client=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .readTimeout(40, TimeUnit.SECONDS).build();
    final Main app;final String auth;final HttpUrl base;
    Dav(Main a,HttpUrl url,String credentials){app=a;base=url;auth=credentials;}
    static void login(Main a){
        LinearLayout form=a.col();form.setPadding(a.dp(20),0,a.dp(20),0);
        EditText addr=new EditText(a),user=new EditText(a),pass=new EditText(a);
        addr.setHint("https://服务器/dav/");user.setHint("用户名（可选）");pass.setHint("应用密码 · 不保存");
        for(EditText t:new EditText[]{addr,user,pass}){t.setSingleLine();t.setSaveEnabled(false);form.addView(t);}
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(a).setTitle("WebDAV 云端导入").setView(form).setNegativeButton("取消",null)
            .setPositiveButton("连接",(d,i)->{
                HttpUrl u=HttpUrl.parse(addr.getText().toString().trim());
                if(u==null||!u.isHttps()||!u.username().isEmpty()||!u.password().isEmpty()){a.toast("请使用不含账号密码的 HTTPS 目录地址");return;}
                String id=user.getText().toString();
                new Dav(a,u,id.isEmpty()?null:Credentials.basic(id,pass.getText().toString(),java.nio.charset.StandardCharsets.UTF_8)).list(u);
            }).show();
    }
    Request.Builder builder(HttpUrl url){
        if(!url.isHttps()||!url.host().equals(base.host())||url.port()!=base.port()||!url.username().isEmpty()||!url.password().isEmpty())throw new IllegalArgumentException("不允许跨站请求");
        Request.Builder b=new Request.Builder().url(url);if(auth!=null)b.header("Authorization",auth);return b;
    }
    void list(HttpUrl dir){
        List<HttpUrl> links=new ArrayList<>();List<Boolean> folders=new ArrayList<>();List<String> names=new ArrayList<>();
        app.work("正在读取云端目录…",()->{
            RequestBody body=RequestBody.create("<d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>",MediaType.parse("application/xml"));
            try(Response res=client.newCall(builder(dir).header("Depth","1").method("PROPFIND",body).build()).execute()){
                if(!res.isSuccessful())throw new IOException("WebDAV "+res.code()+"，请核对目录和凭据");
                String xml=new String(Library.bytes(res.body().byteStream(),5*Library.MB),"UTF-8");
                for(Element e:Jsoup.parse(xml,"",Parser.xmlParser()).select("*|response, response")){
                    HttpUrl url=dir.resolve(e.select("*|href, href").text());
                    if(url==null||!url.host().equals(base.host())||!url.isHttps()||url.port()!=base.port()||
                       url.encodedPath().replaceFirst("/$","").equals(dir.encodedPath().replaceFirst("/$","")))continue;
                    boolean folder=!e.select("*|collection, collection").isEmpty()||url.encodedPath().endsWith("/");
                    List<String> parts=url.pathSegments();String name=parts.get(parts.size()-1);
                    if(name.isEmpty()&&parts.size()>1)name=parts.get(parts.size()-2);
                    if(folder||name.matches("(?i).+\\.(txt|epub|json)")){links.add(url);folders.add(folder);names.add((folder?"目录　":"")+name);}
                }
                return names.toArray(new String[0]);
            }
        },items->{
            if(items.length==0){app.toast("没有可导入的文件");return;}
            app.choice("云端目录",items,i->{
                HttpUrl u=links.get(i);if(folders.get(i)){list(u);return;}
                app.work("下载文件…",()->{
                    try(Response res=client.newCall(builder(u).get().build()).execute()){
                        if(!res.isSuccessful())throw new IOException("下载失败 "+res.code());
                        app.ingest(res.body().byteStream(),names.get(i),names.get(i).toLowerCase(Locale.ROOT).endsWith(".json"));return true;
                    }
                },ok->{});
            });
        });
    }
}
