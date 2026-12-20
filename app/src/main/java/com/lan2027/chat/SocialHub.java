package com.lan2027.chat;

import org.json.*;
import java.util.*;
import java.security.SecureRandom;

/** Server-side social state; only deliberately published information is stored. */
final class SocialHub {
 private final LocalStore store;
 private JSONObject data;
 SocialHub(LocalStore s){store=s;}
 private synchronized JSONObject state()throws Exception{if(data==null){String saved=store.loadState("social");data=saved.isEmpty()?new JSONObject():new JSONObject(saved);if(!data.has("profiles"))data.put("profiles",new JSONObject());if(!data.has("friends"))data.put("friends",new JSONObject());if(!data.has("requests"))data.put("requests",new JSONObject());if(!data.has("posts"))data.put("posts",new JSONArray());}return data;}
 private void persist()throws Exception{store.saveState("social",data.toString());}
 private static String limit(String value,int max){String s=value.trim();return s.length()>max?s.substring(0,max):s;}
 private JSONObject profile(String id)throws Exception{return state().getJSONObject("profiles").optJSONObject(id);}
 private JSONObject friends()throws Exception{return state().getJSONObject("friends");}
 private JSONObject requests()throws Exception{return state().getJSONObject("requests");}
 private String pair(String a,String b){return a.compareTo(b)<0?a+"~"+b:b+"~"+a;}
 private boolean friend(String a,String b)throws Exception{return friends().optBoolean(pair(a,b),false);}
 private boolean allowed(String owner,String viewer,String visibility)throws Exception{return owner.equals(viewer)||"everyone".equals(visibility)||"friends".equals(visibility)&&friend(owner,viewer);}
 private JSONObject minimal(String id)throws Exception{JSONObject p=profile(id);return new JSONObject().put("id",id).put("name",p==null?id:p.optString("name",id));}
 private JSONObject viewProfile(String id,String viewer)throws Exception{JSONObject p=profile(id);JSONObject result=minimal(id);if(p!=null&&allowed(id,viewer,p.optString("visibility","friends"))){for(String k:new String[]{"bio","age","gender","visibility","dm","requests","cover"})if(p.has(k)&&(!k.equals("dm")&&!k.equals("requests")&&!k.equals("visibility")||id.equals(viewer)))result.put(k,p.opt(k));}result.put("friend",friend(id,viewer));result.put("pending",requests().has(viewer+"~"+id));return result;}
 private JSONObject post(String id)throws Exception{JSONArray posts=state().getJSONArray("posts");for(int i=0;i<posts.length();i++){JSONObject p=posts.optJSONObject(i);if(p!=null&&p.optString("id").equals(id))return p;}return null;}
 private boolean canView(JSONObject p,String viewer)throws Exception{return p!=null&&allowed(p.optString("owner"),viewer,p.optString("visibility","friends"));}
 private JSONObject postView(JSONObject p,String viewer)throws Exception{return new JSONObject().put("id",p.optString("id")).put("owner",minimal(p.optString("owner"))).put("text",p.optString("text")).put("at",p.optLong("at")).put("visibility",p.optString("visibility")).put("photo",p.has("media")).put("likes",p.getJSONObject("likes").length()).put("liked",p.getJSONObject("likes").optBoolean(viewer)).put("comments",p.getJSONArray("comments").length());}
 private JSONObject response(String type,Object value)throws Exception{return new JSONObject().put("type",type).put("value",value);}
 private String visibility(String s){return s.equals("everyone")||s.equals("private")||s.equals("friends")?s:"friends";}
 private String dmPrivacy(String s){return visibility(s);}
 private boolean validPhoto(String value){try{return value.length()<=100000&&android.util.Base64.decode(value,android.util.Base64.NO_WRAP).length<=72000;}catch(Exception e){return false;}}
 private JSONObject ensure(String id,String name)throws Exception{JSONObject profiles=state().getJSONObject("profiles");JSONObject p=profiles.optJSONObject(id);if(p==null){p=new JSONObject().put("name",limit(name,80)).put("visibility","friends").put("dm","everyone").put("requests",true);profiles.put(id,p);}else p.put("name",limit(name,80));return p;}
 synchronized void register(String id,String name){try{JSONObject old=profile(id);if(old==null||!old.optString("name").equals(name)){ensure(id,name);persist();}}catch(Exception ignored){}}
 synchronized boolean canMessage(String from,String to){try{JSONObject p=profile(to);if(p==null)return true;return allowed(to,from,p.optString("dm","everyone"));}catch(Exception e){return false;}}
 synchronized JSONObject handle(String id,String name,JSONObject req)throws Exception{
  JSONObject self=ensure(id,name);String action=req.optString("action"),target=limit(req.optString("target"),80);JSONObject other=profile(target);
  if(action.equals("profile"))return response("profile",viewProfile(target.isEmpty()?id:target,id));
  if(action.equals("saveProfile")){self.put("bio",limit(req.optString("bio"),250)).put("age",limit(req.optString("age"),20)).put("gender",limit(req.optString("gender"),20)).put("visibility",visibility(req.optString("visibility"))).put("dm",dmPrivacy(req.optString("dm"))).put("requests",req.optBoolean("requests",true));persist();return response("profile",viewProfile(id,id));}
  if(action.equals("cover")){String photo=req.optString("photo");if(!validPhoto(photo))return response("status","صورة الغلاف أكبر من الحد");if(data.toString().length()>8000000)return response("status","الأرشيف الاجتماعي ممتلئ");self.put("cover",photo);persist();return response("profile",viewProfile(id,id));}
  if(action.equals("request")){if(target.equals(id)||other==null)return response("status","العضو لم يشغّل الملف الاجتماعي بعد");if(friend(id,target))return response("status","أنتما صديقان");if(!other.optBoolean("requests",true))return response("status","العضو لا يستقبل طلبات صداقة");if(requests().length()>=1000)return response("status","قائمة الطلبات ممتلئة");requests().put(id+"~"+target,System.currentTimeMillis());persist();return response("status","تم إرسال طلب الصداقة");}
  if(action.equals("accept")||action.equals("reject")){if(!requests().has(target+"~"+id))return response("status","الطلب غير موجود");requests().remove(target+"~"+id);if(action.equals("accept"))friends().put(pair(id,target),true);persist();return response("status",action.equals("accept")?"تم قبول الصداقة":"تم رفض الطلب");}
  if(action.equals("unfriend")){friends().remove(pair(id,target));persist();return response("status","تمت إزالة الصداقة");}
  if(action.equals("friends")||action.equals("requests")){JSONArray out=new JSONArray();JSONObject rows=action.equals("friends")?friends():requests();Iterator<String> keys=rows.keys();while(keys.hasNext()&&out.length()<100){String[] p=keys.next().split("~",2);if(p.length==2){if(action.equals("friends")&&(p[0].equals(id)||p[1].equals(id)))out.put(minimal(p[0].equals(id)?p[1]:p[0]));else if(action.equals("requests")&&p[1].equals(id))out.put(minimal(p[0]));}}return response(action,out);}
  if(action.equals("publish")){JSONArray posts=state().getJSONArray("posts");if(posts.length()>=250||data.toString().length()>8000000)return response("status","الأرشيف ممتلئ؛ احذف منشوراً تملكه أولاً");String body=limit(req.optString("text"),1000),photo=req.optString("photo");if(body.isEmpty()&&photo.isEmpty())return response("status","أضف محتوى");if(!photo.isEmpty()&&!validPhoto(photo))return response("status","الصورة أكبر من الحد");JSONObject p=new JSONObject().put("id",UUID.randomUUID().toString()).put("owner",id).put("text",body).put("visibility",visibility(req.optString("visibility"))).put("at",System.currentTimeMillis()).put("likes",new JSONObject()).put("comments",new JSONArray());if(!photo.isEmpty())p.put("media",photo);posts.put(p);persist();return response("status","تم نشر المحتوى");}
  if(action.equals("feed")||action.equals("album")){JSONArray out=new JSONArray(),posts=state().getJSONArray("posts");for(int i=posts.length()-1;i>=0&&out.length()<25;i--){JSONObject p=posts.optJSONObject(i);if(canView(p,id)&&(!action.equals("album")||p.optString("owner").equals(target.isEmpty()?id:target)&&p.has("media")))out.put(postView(p,id));}return response("feed",out);}
  JSONObject p=post(req.optString("post"));if(!canView(p,id))return response("status","المنشور غير متاح");
  if(action.equals("delete")){if(!p.optString("owner").equals(id))return response("status","غير مسموح");JSONArray posts=state().getJSONArray("posts");for(int i=0;i<posts.length();i++)if(posts.optJSONObject(i)==p){posts.remove(i);break;}persist();return response("status","تم حذف المنشور");}
  if(action.equals("like")){JSONObject likes=p.getJSONObject("likes");if(likes.has(id))likes.remove(id);else likes.put(id,true);persist();return response("status","تم تحديث الإعجاب");}
  if(action.equals("comments")){return response("comments",new JSONObject().put("id",p.optString("id")).put("rows",p.getJSONArray("comments")));}
  if(action.equals("comment")){JSONArray comments=p.getJSONArray("comments");String comment=limit(req.optString("text"),500);if(comment.isEmpty()||comments.length()>=60)return response("status","لا يمكن إضافة التعليق");comments.put(new JSONObject().put("name",limit(name,80)).put("text",comment).put("at",System.currentTimeMillis()));persist();return response("status","تم إضافة التعليق");}
  if(action.equals("media"))return response("media",p.optString("media",""));
  return response("status","طلب غير معروف");
 }
}
