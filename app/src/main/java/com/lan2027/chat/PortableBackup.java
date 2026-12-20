package com.lan2027.chat;

import java.io.*;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** User-selected, password-protected backup. No admin or cloud key can decrypt it. */
final class PortableBackup {
 private static final byte[] MAGIC={'L','C','B','2','8',1};
 private static final long LIMIT=64L*1024*1024;
 private static SecretKeySpec key(char[] password,byte[] salt)throws Exception{PBEKeySpec spec=new PBEKeySpec(password,salt,180000,256);try{return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(),"AES");}finally{spec.clearPassword();Arrays.fill(password,'\0');}}
 static OutputStream seal(OutputStream target,char[] password)throws Exception{SecureRandom random=new SecureRandom();byte[] salt=new byte[16],iv=new byte[12];random.nextBytes(salt);random.nextBytes(iv);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(password,salt),new GCMParameterSpec(128,iv));cipher.updateAAD(MAGIC);target.write(MAGIC);target.write(salt);target.write(iv);return new CipherOutputStream(target,cipher);}
 static void open(InputStream source,char[] password,File verified)throws Exception{DataInputStream in=new DataInputStream(source);byte[] magic=new byte[MAGIC.length],salt=new byte[16],iv=new byte[12];in.readFully(magic);if(!Arrays.equals(magic,MAGIC))throw new IOException("Unknown backup");in.readFully(salt);in.readFully(iv);Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(password,salt),new GCMParameterSpec(128,iv));cipher.updateAAD(MAGIC);long total=0;try(FileOutputStream out=new FileOutputStream(verified)){byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1){total+=n;if(total>LIMIT)throw new IOException("Backup too large");byte[] plain=cipher.update(b,0,n);if(plain!=null)out.write(plain);}byte[] end=cipher.doFinal();if(end!=null)out.write(end);}catch(Exception ex){verified.delete();throw ex;}}
}
