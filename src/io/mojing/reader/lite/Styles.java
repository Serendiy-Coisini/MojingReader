package io.mojing.reader.lite;

import org.json.*;

final class Styles {
    static void apply(Main a,String data){
        try{
            Object parsed=new JSONTokener(data).nextValue();
            JSONArray list=parsed instanceof JSONArray?(JSONArray)parsed:new JSONArray().put(parsed);
            String[] names=new String[list.length()];
            for(int i=0;i<names.length;i++){
                JSONObject opt=list.getJSONObject(i);
                if(!opt.has("textSize"))throw new JSONException("不是阅读配置");
                names[i]=opt.optString("name","阅读样式 "+(i+1));
            }
            a.choice("选择要应用的排版",names,i->{
                JSONObject j=list.optJSONObject(i);
                String[] fields={"textSize:size:12:45","textBold:bold:0:1","letterSpacing:space:0:20","lineSpacingExtra:line:0:35","paragraphSpacing:para:0:50","bgAlpha:opacity:10:100","titleSize:headSize:0:14","titleTopSpacing:headTop:0:70","titleBottomSpacing:headBottom:0:70"};
                for(String field:fields){
                    String[] keys=field.split(":");if(j.has(keys[0]))a.put(keys[1],Math.min(Integer.parseInt(keys[3]),Math.max(Integer.parseInt(keys[2]),j.optInt(keys[0]))));
                }
                for(String side:new String[]{"Left","Right","Top","Bottom"}){
                    if(j.has("padding"+side))a.put(side.toLowerCase(java.util.Locale.ROOT),Math.min(72,Math.max(0,j.optInt("padding"+side))));
                    for(String bar:new String[]{"header","footer"})if(j.has(bar+"Padding"+side))
                        a.put(bar+side.charAt(0),Math.min(42,Math.max(0,j.optInt(bar+"Padding"+side))));
                }
                if(j.has("paragraphIndent"))a.put("indent",Math.min(4,j.optString("paragraphIndent").length()));
                if(j.has("showHeaderLine"))a.put("hline",j.optBoolean("showHeaderLine")?1:0);
                if(j.has("showFooterLine"))a.put("fline",j.optBoolean("showFooterLine")?1:0);
                if(j.optString("bgStr").contains("烟雨青墨"))a.put("paper",0);
                String color=j.optString("textColor","");
                if(color.matches("#[0-9A-Fa-f]{6}"))a.prefs.edit().putString("ink",color).apply();
                a.toast("排版已应用，外部字体和图片请另行导入");
            });
        }catch(Exception e){a.toast("需要墨境 readConfig.json 格式");}
    }
}
