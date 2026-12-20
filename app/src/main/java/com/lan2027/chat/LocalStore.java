package com.lan2027.chat;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.*;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;

/** App-private archive. The admin database contains only received operational updates. */
public final class LocalStore extends SQLiteOpenHelper {
 private static final String ALIAS="LANChat2027LocalDbKey", INDEX_ALIAS="LANChat2027ThreadIndex";
 private static final char SEP=31;
 private final Context app;
 private final File cha,ad;
 private SQLiteDatabase adminDb;
 private SecretKey encryptionKey,indexKey;
 private boolean initialized=false;
 private static String databasePath(Context ctx){File d=new File(ctx.getFilesDir(),"cha");d.mkdirs();return new File(d,"chat.db").getAbsolutePath();}
 public LocalStore(Context ctx){super(ctx,databasePath(ctx),null,1);app=ctx.getApplicationContext();cha=new File(app.getFilesDir(),"cha");ad=new File(app.getFilesDir(),"ad");}
 @Override public void onCreate(SQLiteDatabase db){
  db.execSQL("CREATE TABLE messages (_id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, thread_key TEXT NOT NULL, data BLOB NOT NULL)");
  db.execSQL("CREATE INDEX messages_thread ON messages(thread_key,_id)");
  db.execSQL("CREATE TABLE conversations (thread_key TEXT PRIMARY KEY, data BLOB NOT NULL)");
  db.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)");
 }
 @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV){}
 private synchronized SecretKey key() throws Exception {
  if(encryptionKey!=null)return encryptionKey;
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(!ks.containsAlias(ALIAS)){KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());gen.generateKey();}
  return encryptionKey=(SecretKey)ks.getKey(ALIAS,null);
 }
 private synchronized String threadKey(String scope)throws Exception{
  if(indexKey==null){KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias(INDEX_ALIAS)){KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256,"AndroidKeyStore");generator.init(new KeyGenParameterSpec.Builder(INDEX_ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY).setDigests(KeyProperties.DIGEST_SHA256).build());generator.generateKey();}indexKey=(SecretKey)ks.getKey(INDEX_ALIAS,null);}
  Mac mac=Mac.getInstance("HmacSHA256");mac.init(indexKey);return Base64.encodeToString(mac.doFinal(scope.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP|Base64.URL_SAFE);
 }
 private byte[] sealBytes(byte[] data)throws Exception{Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] iv=cipher.getIV(),payload=cipher.doFinal(data);return ByteBuffer.allocate(1+iv.length+payload.length).put((byte)iv.length).put(iv).put(payload).array();}
 private byte[] openBytes(byte[] data)throws Exception{ByteBuffer buf=ByteBuffer.wrap(data);int n=buf.get()&255;if(n!=12||buf.remaining()<=n)throw new IOException("Invalid archive record");byte[] iv=new byte[n];buf.get(iv);byte[] payload=new byte[buf.remaining()];buf.get(payload);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new javax.crypto.spec.GCMParameterSpec(128,iv));return cipher.doFinal(payload);}
 private byte[] seal(String text)throws Exception{return sealBytes(text.getBytes(StandardCharsets.UTF_8));}
 private String open(byte[] data)throws Exception{return new String(openBytes(data),StandardCharsets.UTF_8);}
 private void atomic(File file,byte[] bytes)throws IOException{File parent=file.getParentFile();if(parent!=null&&!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Storage unavailable");AtomicFile f=new AtomicFile(file);FileOutputStream out=f.startWrite();try{out.write(bytes);f.finishWrite(out);}catch(IOException ex){f.failWrite(out);throw ex;}}
 private File folder(String name){File f=new File(cha,name);f.mkdirs();return f;}
 private SQLiteDatabase adDb(){
  if(adminDb==null||!adminDb.isOpen()){ad.mkdirs();adminDb=SQLiteDatabase.openOrCreateDatabase(new File(ad,"updates.db"),null);adminDb.execSQL("CREATE TABLE IF NOT EXISTS devices (device_id TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, data BLOB NOT NULL)");adminDb.execSQL("CREATE TABLE IF NOT EXISTS summaries (member TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, data BLOB NOT NULL)");}
  return adminDb;
 }
 /** Preserve old encrypted database until import has committed. Import is transactional and idempotent. */
 public synchronized void initialize()throws Exception{
  if(initialized)return;
  for(String name:new String[]{"profiles","images","voice","videos","sounds","icons"})folder(name);
  ad.mkdirs();new File(app.getFilesDir(),"uap").mkdirs();key();if(!new File(new File(app.getFilesDir(),"uap"),"rooms.enc").exists())saveUpdates("{\"rooms\":[\"عام\"],\"icons\":{}}");SQLiteDatabase db=getWritableDatabase();adDb();
  db.execSQL("CREATE TABLE IF NOT EXISTS delivery (mid TEXT PRIMARY KEY, local_id INTEGER UNIQUE NOT NULL, outgoing INTEGER NOT NULL, status INTEGER NOT NULL, packet BLOB)");
  db.execSQL("CREATE TABLE IF NOT EXISTS routes (mid TEXT PRIMARY KEY, origin TEXT NOT NULL, data BLOB NOT NULL)");
  db.execSQL("CREATE INDEX IF NOT EXISTS route_origin ON routes(origin)");
  db.execSQL("CREATE TABLE IF NOT EXISTS route_pending (recipient TEXT NOT NULL, mid TEXT NOT NULL, PRIMARY KEY(recipient,mid))");
  if(DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM meta WHERE k='legacy_imported'",null)==0){
   File legacy=app.getDatabasePath("lanchat_private.db");db.beginTransaction();
   try{
    if(legacy.exists()&&!legacy.equals(new File(databasePath(app))))try(SQLiteDatabase old=SQLiteDatabase.openDatabase(legacy.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY)){
     try(Cursor c=old.rawQuery("SELECT at,data FROM messages ORDER BY _id",null)){while(c.moveToNext()){String event;try{event=open(c.getBlob(1));}catch(Exception damaged){event="تعذر استعادة سجل قديم؛ الأصل محفوظ";}try{persist(db,event,c.getLong(0));}catch(IllegalArgumentException damaged){persist(db,scope(event)+SEP+"تعذر قراءة وسائط سجل قديم؛ الأصل محفوظ",c.getLong(0));}}}
     try(Cursor c=old.rawQuery("SELECT device_id,updated_at,data FROM devices",null)){while(c.moveToNext()){ContentValues v=new ContentValues();v.put("device_id",c.getString(0));v.put("updated_at",c.getLong(1));v.put("data",c.getBlob(2));adDb().insertWithOnConflict("devices",null,v,SQLiteDatabase.CONFLICT_IGNORE);}}
    }
    db.execSQL("INSERT INTO meta(k,v) VALUES ('legacy_imported','1')");db.setTransactionSuccessful();
   }finally{db.endTransaction();}
  }
  File oldAvatar=new File(app.getFilesDir(),"avatar.png"),newAvatar=new File(folder("profiles"),"avatar.enc");
  if(oldAvatar.exists()&&!newAvatar.exists()){byte[] original=java.nio.file.Files.readAllBytes(oldAvatar.toPath());atomic(newAvatar,sealBytes(original));if(Arrays.equals(original,openBytes(java.nio.file.Files.readAllBytes(newAvatar.toPath()))))oldAvatar.delete();}
  installAssets();initialized=true;
 }
 private static String scope(String event){int i=event.indexOf(SEP);return i<0?"r:عام":event.substring(0,i);}
 private static String body(String event){int i=event.indexOf(SEP);return i<0?event:event.substring(i+1);}
 private static String kind(String body){if(body.startsWith("@image:"))return "images";if(body.startsWith("@voice:"))return "voice";if(body.startsWith("@video:"))return "videos";return null;}
 private static String sha(byte[] bytes)throws Exception{StringBuilder hex=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();}
 private long persist(SQLiteDatabase db,String event,long at)throws Exception{
  String thread=scope(event),text=body(event),type=kind(text),key=threadKey(thread);
  if(type!=null){byte[] media=Base64.decode(text.substring(7),Base64.NO_WRAP);if(media.length>260000)throw new IOException("Media too large");String ref=sha(media);File f=new File(folder(type),ref+".enc");if(!f.exists())atomic(f,sealBytes(media));text="@archive:"+type+":"+ref;}
  ContentValues convo=new ContentValues();convo.put("thread_key",key);convo.put("data",seal(thread));db.insertWithOnConflict("conversations",null,convo,SQLiteDatabase.CONFLICT_IGNORE);
  ContentValues values=new ContentValues();values.put("at",at);values.put("thread_key",key);values.put("data",seal(text));return db.insertOrThrow("messages",null,values);
 }
 public synchronized boolean addMessage(String event){try{initialize();SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{persist(db,event,System.currentTimeMillis());db.setTransactionSuccessful();}finally{db.endTransaction();}return true;}catch(Exception ex){android.util.Log.e("LANChat","Save message failed",ex);return false;}}
 private String hydrate(String text)throws Exception{
  if(!text.startsWith("@archive:"))return text;String[] p=text.split(":",3);if(p.length!=3||!p[2].matches("[0-9a-f]{64}"))throw new IOException("Invalid media reference");String tag=p[1].equals("images")?"@image:":p[1].equals("voice")?"@voice:":p[1].equals("videos")?"@video:":null;if(tag==null)throw new IOException("Unknown media type");File f=new File(folder(p[1]),p[2]+".enc");return tag+Base64.encodeToString(openBytes(java.nio.file.Files.readAllBytes(f.toPath())),Base64.NO_WRAP);
 }
 public static final class Entry{public final long id;public final String text,mid;public final boolean outgoing;public final int status;Entry(long id,String text,String mid,boolean outgoing,int status){this.id=id;this.text=text;this.mid=mid;this.outgoing=outgoing;this.status=status;}}
 /** A new message and its receipt are committed together, including the retry packet. */
 public synchronized int track(String event,String mid,boolean outgoing,String packet)throws Exception{
  initialize();SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{try(Cursor c=db.rawQuery("SELECT outgoing,status FROM delivery WHERE mid=?",new String[]{mid})){if(c.moveToFirst()){if((c.getInt(0)!=0)!=outgoing)throw new IOException("Message ID collision");return c.getInt(1);}}
   long local=persist(db,event,System.currentTimeMillis());ContentValues v=new ContentValues();v.put("mid",mid);v.put("local_id",local);v.put("outgoing",outgoing?1:0);v.put("status",outgoing?0:2);if(outgoing)v.put("packet",seal(packet));db.insertOrThrow("delivery",null,v);db.setTransactionSuccessful();return -1;
  }finally{db.endTransaction();}
 }
 public synchronized int receipt(String mid,boolean outgoing,int next)throws Exception{
  initialize();SQLiteDatabase db=getWritableDatabase();String[] args={mid,outgoing?"1":"0"};int old;try(Cursor c=db.rawQuery("SELECT status FROM delivery WHERE mid=? AND outgoing=?",args)){if(!c.moveToFirst())return -1;old=c.getInt(0);}
  if(old==4||next<=old)return old;ContentValues v=new ContentValues();v.put("status",next);if(next>=2)v.putNull("packet");db.update("delivery",v,"mid=? AND outgoing=?",args);return next;
 }
 public synchronized List<String> retryPackets()throws Exception{initialize();List<String> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT packet FROM delivery WHERE outgoing=1 AND status<2 AND packet IS NOT NULL ORDER BY local_id LIMIT 100",null)){while(c.moveToNext())out.add(open(c.getBlob(0)));}return out;}
 public synchronized List<String> recentReceipts()throws Exception{initialize();List<String> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT mid,status FROM delivery WHERE outgoing=0 ORDER BY local_id DESC LIMIT 300",null)){while(c.moveToNext())out.add("ACK2|"+c.getString(0)+"|"+c.getInt(1));}return out;}
 public synchronized org.json.JSONObject route(String mid)throws Exception{initialize();try(Cursor c=getReadableDatabase().rawQuery("SELECT data FROM routes WHERE mid=?",new String[]{mid})){return c.moveToFirst()?new org.json.JSONObject(open(c.getBlob(0))):null;}}
 public synchronized void saveRoute(String mid,org.json.JSONObject route)throws Exception{
  initialize();SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{org.json.JSONObject targets=route.getJSONObject("targets");boolean pending=false;db.delete("route_pending","mid=?",new String[]{mid});Iterator<String> ids=targets.keys();while(ids.hasNext()){String id=ids.next();if(targets.optInt(id)<2){pending=true;ContentValues t=new ContentValues();t.put("recipient",threadKey("recipient:"+id));t.put("mid",mid);db.insertOrThrow("route_pending",null,t);}}if(!pending&&targets.length()>0)route.remove("packet");ContentValues v=new ContentValues();v.put("mid",mid);v.put("origin",threadKey("origin:"+route.getString("origin")));v.put("data",seal(route.toString()));db.insertWithOnConflict("routes",null,v,SQLiteDatabase.CONFLICT_REPLACE);db.setTransactionSuccessful();}finally{db.endTransaction();}
 }
 public synchronized List<org.json.JSONObject> pendingRoutes(String recipient)throws Exception{initialize();List<org.json.JSONObject> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT r.mid,r.data FROM route_pending p JOIN routes r ON r.mid=p.mid WHERE p.recipient=? LIMIT 60",new String[]{threadKey("recipient:"+recipient)})){while(c.moveToNext()){org.json.JSONObject r=new org.json.JSONObject(open(c.getBlob(1)));r.put("mid",c.getString(0));out.add(r);}}return out;}

 public synchronized List<String> originRoutes(String origin)throws Exception{initialize();List<String> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT mid,data FROM routes WHERE origin=? ORDER BY rowid DESC LIMIT 300",new String[]{threadKey("origin:"+origin)})){while(c.moveToNext()){org.json.JSONObject r=new org.json.JSONObject(open(c.getBlob(1)));out.add("STATUS2|"+c.getString(0)+"|"+r.optInt("status",1));}}return out;}

 public synchronized List<Entry> conversation(String scope,long before,int limit)throws Exception{
  initialize();List<Entry> result=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT m._id,m.data,d.mid,d.outgoing,d.status FROM messages m LEFT JOIN delivery d ON d.local_id=m._id WHERE m.thread_key=? AND m._id<? ORDER BY m._id DESC LIMIT ?",new String[]{threadKey(scope),String.valueOf(before),String.valueOf(Math.min(50,limit))})){while(c.moveToNext()){String content;try{content=hydrate(open(c.getBlob(1)));}catch(Exception ex){content="تعذر قراءة العنصر المحفوظ";}result.add(new Entry(c.getLong(0),content,c.getString(2),c.getInt(3)!=0,c.getInt(4)));}}Collections.reverse(result);return result;
 }
 public synchronized List<String> conversations()throws Exception{initialize();List<String> list=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT data FROM conversations",null)){while(c.moveToNext())list.add(open(c.getBlob(0)));}return list;}
 public synchronized String summary()throws Exception{initialize();long count=DatabaseUtils.longForQuery(getReadableDatabase(),"SELECT COUNT(*) FROM messages",null);long threads=DatabaseUtils.longForQuery(getReadableDatabase(),"SELECT COUNT(*) FROM conversations",null);return "الإصدار 28 • أرشيف محلي نشط • المحادثات "+threads+" • الرسائل "+count;}
 public synchronized void putDevice(String id,String description){try{ContentValues v=new ContentValues();v.put("device_id",id);v.put("updated_at",System.currentTimeMillis());v.put("data",seal(description));adDb().insertWithOnConflict("devices",null,v,SQLiteDatabase.CONFLICT_REPLACE);}catch(Exception ex){android.util.Log.e("LANChat","Save device failed",ex);}}
 public synchronized List<String> knownDevices(){List<String> values=new ArrayList<>();try(Cursor c=adDb().rawQuery("SELECT device_id,updated_at,data FROM devices ORDER BY updated_at DESC LIMIT 400",null)){while(c.moveToNext())try{values.add(c.getString(0)+" • "+open(c.getBlob(2))+" • "+new Date(c.getLong(1)));}catch(Exception ignored){}}catch(Exception ex){android.util.Log.e("LANChat","Read devices failed",ex);}return values;}
 public synchronized void putSummary(String member,String summary){try{ContentValues v=new ContentValues();v.put("member",member);v.put("updated_at",System.currentTimeMillis());v.put("data",seal(summary));adDb().insertWithOnConflict("summaries",null,v,SQLiteDatabase.CONFLICT_REPLACE);}catch(Exception ex){android.util.Log.e("LANChat","Save summary failed",ex);}}
 public synchronized String getSummary(String member){try(Cursor c=adDb().rawQuery("SELECT updated_at,data FROM summaries WHERE member=?",new String[]{member})){if(c.moveToFirst())return open(c.getBlob(1))+"\nآخر مزامنة: "+new Date(c.getLong(0));}catch(Exception ignored){}return "لا يوجد ملخص مشارك"; }
 public synchronized void clearSummary(String member){try{adDb().delete("summaries","member=?",new String[]{member});}catch(Exception ignored){}}
 public synchronized void saveProfile(String name,String symbol,String id){try{org.json.JSONObject json=new org.json.JSONObject();json.put("name",name);json.put("avatar",symbol);json.put("id",id);atomic(new File(folder("profiles"),"profile.enc"),seal(json.toString()));}catch(Exception ex){android.util.Log.e("LANChat","Save profile failed",ex);}}
 public synchronized void saveAvatar(byte[] bytes)throws Exception{initialize();atomic(new File(folder("profiles"),"avatar.enc"),sealBytes(bytes));}
 public synchronized byte[] avatar(){try{initialize();File f=new File(folder("profiles"),"avatar.enc");return f.exists()?openBytes(java.nio.file.Files.readAllBytes(f.toPath())):null;}catch(Exception e){return null;}}
 public synchronized void saveRoomIcons(Map<String,String> icons){try{atomic(new File(folder("icons"),"rooms.enc"),seal(new org.json.JSONObject(icons).toString()));}catch(Exception ignored){}}
 public synchronized void exportArchive(OutputStream out,org.json.JSONObject profile)throws Exception{initialize();BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(out,StandardCharsets.UTF_8));byte[] avatar=avatar();if(avatar!=null)profile.put("avatarData",Base64.encodeToString(avatar,Base64.NO_WRAP));profile.put("kind","profile");writer.write(profile.toString());writer.newLine();long total=0;try(Cursor c=getReadableDatabase().rawQuery("SELECT c.data,m.data,m.at FROM messages m JOIN conversations c ON c.thread_key=m.thread_key ORDER BY m._id",null)){while(c.moveToNext()){String event=open(c.getBlob(0))+SEP+hydrate(open(c.getBlob(1)));String line=new org.json.JSONObject().put("kind","message").put("event",event).put("at",c.getLong(2)).toString();total+=line.getBytes(StandardCharsets.UTF_8).length;if(total>60L*1024*1024)throw new IOException("Backup exceeds limit");writer.write(line);writer.newLine();}}writer.flush();}
 public synchronized org.json.JSONObject importArchive(File verified,String role)throws Exception{initialize();SQLiteDatabase db=getWritableDatabase();if(DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM messages",null)>0)throw new IOException("Restore requires an empty archive");org.json.JSONObject profile;db.beginTransaction();try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(verified),StandardCharsets.UTF_8))){String first=in.readLine();if(first==null)throw new IOException("Missing profile");profile=new org.json.JSONObject(first);if(!"profile".equals(profile.optString("kind"))||!role.equals(profile.optString("role")))throw new IOException("Invalid archive");String line;while((line=in.readLine())!=null){if(line.length()>400000)throw new IOException("Record too large");org.json.JSONObject row=new org.json.JSONObject(line);if(!"message".equals(row.optString("kind")))throw new IOException("Invalid record");persist(db,row.getString("event"),row.getLong("at"));}db.setTransactionSuccessful();}finally{db.endTransaction();}String encoded=profile.optString("avatarData");if(!encoded.isEmpty()){byte[] bytes=Base64.decode(encoded,Base64.NO_WRAP);if(bytes.length<=500000)saveAvatar(bytes);}return profile;}
 public synchronized void saveState(String slot,String json)throws Exception{if(!slot.matches("[a-z]{1,24}"))throw new IOException("Invalid state slot");atomic(new File(folder("profiles"),slot+".enc"),seal(json));}
 public synchronized String loadState(String slot)throws Exception{if(!slot.matches("[a-z]{1,24}"))return "";File f=new File(folder("profiles"),slot+".enc");return f.exists()?open(java.nio.file.Files.readAllBytes(f.toPath())):"";}
 public synchronized void saveUpdates(String json)throws Exception{File f=new File(new File(app.getFilesDir(),"uap"),"rooms.enc");atomic(f,seal(json));}
 public synchronized String loadUpdates(){try{File f=new File(new File(app.getFilesDir(),"uap"),"rooms.enc");return f.exists()?open(java.nio.file.Files.readAllBytes(f.toPath())):"";}catch(Exception e){return "";}}
 @Override public synchronized void close(){if(adminDb!=null){adminDb.close();adminDb=null;}super.close();initialized=false;}
 public File sound(boolean sent){return new File(folder("sounds"),sent?"sent.wav":"received.wav");}
 private void installAssets()throws Exception{
  for(boolean sent:new boolean[]{true,false}){File f=sound(sent);if(!f.exists()){int rate=16000,n=sent?1600:2880;ByteBuffer out=ByteBuffer.allocate(44+n*2).order(java.nio.ByteOrder.LITTLE_ENDIAN);out.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36+n*2).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(n*2);for(int i=0;i<n;i++){double envelope=Math.min(1,i/100.0)*Math.max(0,1-i/(double)n);out.putShort((short)(6500*envelope*Math.sin(2*Math.PI*(sent?740:520)*i/rate)));}atomic(f,out.array());}}
  File icon=new File(folder("icons"),"chat.png");if(!icon.exists()){android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(96,96,android.graphics.Bitmap.Config.ARGB_8888);android.graphics.Canvas c=new android.graphics.Canvas(b);android.graphics.Paint p=new android.graphics.Paint(3);p.setColor(0xff167e77);c.drawCircle(48,48,46,p);p.setColor(0xffffffff);c.drawRoundRect(22,25,74,63,12,12,p);android.graphics.Path path=new android.graphics.Path();path.moveTo(31,58);path.lineTo(31,74);path.lineTo(47,58);path.close();c.drawPath(path,p);ByteArrayOutputStream bytes=new ByteArrayOutputStream();b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,bytes);atomic(icon,bytes.toByteArray());b.recycle();}
 }
}
