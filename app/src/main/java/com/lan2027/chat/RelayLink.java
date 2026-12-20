package com.lan2027.chat;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.json.JSONObject;

/** Optional TLS relay, with normal Android certificate and hostname validation. */
final class RelayLink implements AutoCloseable {
 static final class Config {
  final String host,tenant,key,network;final int port;
  Config(String host,int port,String tenant,String key,String network){this.host=host;this.port=port;this.tenant=tenant;this.key=key;this.network=network;}
  boolean valid(){return host.matches("[A-Za-z0-9.-]{1,253}")&&port>0&&port<=65535&&tenant.matches("[A-Za-z0-9_-]{1,80}")&&key.matches("[A-Za-z0-9_-]{24,160}");}
  String json()throws Exception{return new JSONObject().put("host",host).put("port",port).put("tenant",tenant).put("key",key).put("network",network).toString();}
  static Config parse(String json){try{JSONObject o=new JSONObject(json);Config c=new Config(o.getString("host"),o.getInt("port"),o.getString("tenant"),o.getString("key"),o.optString("network",""));return c.valid()?c:null;}catch(Exception e){return null;}}
 }
 private final Config config;private final int localPort;
 private final ExecutorService work=Executors.newCachedThreadPool();
 private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
 private volatile boolean running=true;
 private volatile boolean controlConnected=false;
 RelayLink(Config config,int port){this.config=config;localPort=port;}
 boolean connected(){return controlConnected;}
 static SSLSocket open(Config c)throws IOException{
  SSLSocket s=(SSLSocket)SSLSocketFactory.getDefault().createSocket();s.connect(new InetSocketAddress(c.host,c.port),8000);s.setSoTimeout(12000);
  SSLParameters params=s.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");s.setSSLParameters(params);s.startHandshake();return s;
 }
 static void line(Socket s,String value)throws IOException{s.getOutputStream().write((value+"\n").getBytes(StandardCharsets.UTF_8));s.getOutputStream().flush();}
 static String read(Socket s)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();int ch;while((ch=s.getInputStream().read())!=-1){if(ch==10)return b.toString("UTF-8");if(ch!=13)b.write(ch);if(b.size()>1024)throw new IOException("Relay response too large");}throw new EOFException();}
 static Socket openUser(Config c)throws IOException{SSLSocket s=open(c);try{line(s,"USER|"+c.tenant+"|"+c.key);if(!"OK".equals(read(s)))throw new IOException("Relay unavailable");return s;}catch(IOException e){s.close();throw e;}}
 void start(){work.execute(()->{while(running){try(SSLSocket control=open(config)){sockets.add(control);line(control,"ADMIN|"+config.tenant+"|"+config.key);if(!"OK".equals(read(control)))throw new IOException("Relay sign-in failed");control.setSoTimeout(0);controlConnected=true;while(running){String pair=read(control);if(pair.startsWith("PAIR|")){String id=pair.substring(5);if(id.matches("[A-Za-z0-9_-]{16,80}"))work.execute(()->pair(id));}}}catch(Exception ignored){}finally{controlConnected=false;sockets.removeIf(Socket::isClosed);}try{Thread.sleep(3000);}catch(InterruptedException e){return;}}});}
 private void pair(String id){try(Socket local=new Socket("127.0.0.1",localPort);SSLSocket remote=open(config)){sockets.add(local);sockets.add(remote);line(remote,"BRIDGE|"+config.tenant+"|"+config.key+"|"+id);if(!"OK".equals(read(remote)))return;remote.setSoTimeout(0);Future<?> reverse=work.submit(()->copy(local,remote));copy(remote,local);reverse.cancel(true);}catch(Exception ignored){}finally{sockets.removeIf(Socket::isClosed);}}
 private void copy(Socket from,Socket to){try{byte[] b=new byte[16384];InputStream in=from.getInputStream();OutputStream out=to.getOutputStream();int n;while(running&&(n=in.read(b))!=-1){out.write(b,0,n);out.flush();}}catch(Exception ignored){}finally{try{to.close();}catch(IOException ignored){}try{from.close();}catch(IOException ignored){}}}
 @Override public void close(){running=false;controlConnected=false;for(Socket s:sockets)try{s.close();}catch(IOException ignored){}work.shutdownNow();}
}
