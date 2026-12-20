package com.lan2027.chat;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Private app database. Every message and device description is AES-GCM encrypted. */
public final class LocalStore extends SQLiteOpenHelper {
 private static final String ALIAS="LANChat2027LocalDbKey";
 public LocalStore(Context ctx){super(ctx,"lanchat_private.db",null,1);}
 @Override public void onCreate(SQLiteDatabase db){
  db.execSQL("CREATE TABLE messages (_id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, data BLOB NOT NULL)");
  db.execSQL("CREATE TABLE devices (device_id TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, data BLOB NOT NULL)");
 }
 @Override public void onUpgrade(SQLiteDatabase db,int oldV,int newV){}
 private synchronized SecretKey key() throws Exception {
  KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
  if(!store.containsAlias(ALIAS)){
   KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
   gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
   gen.generateKey();
  }
  return (SecretKey)store.getKey(ALIAS,null);
 }
 private byte[] seal(String text) throws Exception{
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
  byte[] iv=cipher.getIV(),payload=cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
  return ByteBuffer.allocate(1+iv.length+payload.length).put((byte)iv.length).put(iv).put(payload).array();
 }
 private String open(byte[] data) throws Exception{
  ByteBuffer buf=ByteBuffer.wrap(data);int n=buf.get()&255;if(n!=12||buf.remaining()<=n)return "";
  byte[] iv=new byte[n];buf.get(iv);byte[] payload=new byte[buf.remaining()];buf.get(payload);
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new javax.crypto.spec.GCMParameterSpec(128,iv));
  return new String(cipher.doFinal(payload),StandardCharsets.UTF_8);
 }
 public synchronized void addMessage(String text){
  try{
   ContentValues values=new ContentValues();values.put("at",System.currentTimeMillis());values.put("data",seal(text));
   getWritableDatabase().insertOrThrow("messages",null,values);
   getWritableDatabase().execSQL("DELETE FROM messages WHERE _id NOT IN (SELECT _id FROM messages ORDER BY _id DESC LIMIT 2000)");
  }catch(Exception ex){android.util.Log.e("LANChat","Save message failed",ex);}
 }
 public synchronized List<String> recentMessages(int count){
  List<String> result=new ArrayList<>();
  try(Cursor c=getReadableDatabase().rawQuery("SELECT data FROM (SELECT _id,data FROM messages ORDER BY _id DESC LIMIT ?) ORDER BY _id ASC",new String[]{String.valueOf(count)})){
   while(c.moveToNext())try{result.add(open(c.getBlob(0)));}catch(Exception ignored){}
  }catch(Exception ex){android.util.Log.e("LANChat","Read history failed",ex);}
  return result;
 }
 public synchronized void putDevice(String id,String description){
  try{ContentValues values=new ContentValues();values.put("device_id",id);values.put("updated_at",System.currentTimeMillis());values.put("data",seal(description));getWritableDatabase().insertWithOnConflict("devices",null,values,SQLiteDatabase.CONFLICT_REPLACE);}
  catch(Exception ex){android.util.Log.e("LANChat","Save device failed",ex);}
 }
 public synchronized List<String> knownDevices(){
  List<String> values=new ArrayList<>();
  try(Cursor c=getReadableDatabase().rawQuery("SELECT device_id,updated_at,data FROM devices ORDER BY updated_at DESC LIMIT 400",null)){
   while(c.moveToNext())try{values.add(c.getString(0)+" • "+open(c.getBlob(2))+" • "+new java.util.Date(c.getLong(1)));}catch(Exception ignored){}
  }catch(Exception ex){android.util.Log.e("LANChat","Read devices failed",ex);}
  return values;
 }
}
