package com.lan2027.chat;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.*;
import android.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

/** Salted room password verifier + one-use challenge. Raw password is not sent on the wire. */
final class RoomSecurity {
 private final LocalStore storage;private final SecureRandom random=new SecureRandom();
 private JSONObject locks;
 private final ConcurrentHashMap<String,Challenge> pending=new ConcurrentHashMap<>();
 private static final class Challenge {final String room,nonce;final long expires;Challenge(String r,String n){room=r;nonce=n;expires=System.currentTimeMillis()+60000;}}
 RoomSecurity(LocalStore s){storage=s;}
 private synchronized JSONObject locks()throws Exception{if(locks==null){String saved=storage.loadState("roomlocks");locks=saved.isEmpty()?new JSONObject():new JSONObject(saved);}return locks;}
 static String encode(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
 static byte[] decode(String s){return Base64.decode(s,Base64.NO_WRAP);}
 private String random(int n){byte[] b=new byte[n];random.nextBytes(b);return encode(b);}
 static byte[] derive(String password,String salt)throws Exception{PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),decode(salt),120000,256);try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}finally{spec.clearPassword();}}
 static String proof(String password,String salt,String nonce)throws Exception{return encode(mac(derive(password,salt),nonce));}
 private static byte[] mac(byte[] key,String nonce)throws Exception{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));return mac.doFinal(decode(nonce));}
 synchronized boolean locked(String room){try{return locks().has(room);}catch(Exception e){return true;}}
 synchronized void set(String room,String password)throws Exception{if(password.isEmpty())locks().remove(room);else{String salt=random(16);locks().put(room,new JSONObject().put("salt",salt).put("verifier",encode(derive(password,salt))));}storage.saveState("roomlocks",locks().toString());}
 synchronized String challenge(String client,String room)throws Exception{JSONObject lock=locks().optJSONObject(room);if(lock==null)return "";String nonce=random(24);pending.put(client,new Challenge(room,nonce));return "ROOM_LOCKED|"+room+"|"+lock.getString("salt")+"|"+nonce;}
 synchronized boolean verify(String client,String room,String proof){try{Challenge c=pending.remove(client);JSONObject lock=locks().optJSONObject(room);return c!=null&&c.room.equals(room)&&System.currentTimeMillis()<=c.expires&&lock!=null&&MessageDigest.isEqual(mac(decode(lock.getString("verifier")),c.nonce),decode(proof));}catch(Exception e){return false;}}
 void forget(String client){pending.remove(client);}
}
