package com.lan2027.chat;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
 static final int PORT=39393, DISCOVERY=39394;
 final ExecutorService pool=Executors.newCachedThreadPool();
 final List<Client> clients=new CopyOnWriteArrayList<>();
 final Set<String> blocked=ConcurrentHashMap.newKeySet();
 final Map<String,String> identities=new ConcurrentHashMap<>();
 volatile ServerSocket server; volatile Socket socket; volatile PrintWriter output;
 volatile boolean active=true; boolean admin;
 String username,token,room="عام",userId="",avatar="👤";
 static final int PICK_AVATAR=124;
 ImageView avatarView; TextView avatarSymbol; LinearLayout directory; EditText searchField; final Map<String,String> peers=new ConcurrentHashMap<>(); final Set<String> knownRooms=ConcurrentHashMap.newKeySet();
 LinearLayout messages; TextView status; EditText draft,ip,roomInput;
 static class Client {
  final Socket socket; final BufferedReader reader; final PrintWriter writer;
  String id="",name="",token="",room="عام",avatar="👤";
  Client(Socket s)throws Exception {socket=s;reader=new BufferedReader(new InputStreamReader(s.getInputStream(),"UTF-8"));writer=new PrintWriter(new OutputStreamWriter(s.getOutputStream(),"UTF-8"),true);}
  void send(String text){writer.println(text);}
 }
 public void onCreate(Bundle b){super.onCreate(b);admin=getPackageName().endsWith(".admin");username=getPreferences(0).getString("name",admin?"المدير":"مستخدم");token=getPreferences(0).getString("token","");if(token.isEmpty()){token=UUID.randomUUID().toString();getPreferences(0).edit().putString("token",token).apply();}avatar=getPreferences(0).getString("avatar","👤");knownRooms.add("عام");draw();if(admin)startServer();else discover();}
 TextView label(String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(17);t.setTextColor(Color.rgb(26,46,66));t.setPadding(12,12,12,12);return t;}
 EditText edit(String hint,String value){EditText e=new EditText(this);e.setSingleLine();e.setHint(hint);e.setText(value);return e;}
 Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setTextColor(Color.WHITE);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(28,104,172)));b.setAllCaps(false);b.setOnClickListener(v->r.run());return b;}
 void draw(){
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(16,12,16,12);root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);root.setBackgroundColor(Color.rgb(237,244,252));setContentView(root);
  TextView title=label(admin?"🛡️ LAN Chat 2027 | المدير":"💬 LAN Chat 2027 | المستخدم");title.setTextSize(22);root.addView(title);
  LinearLayout profile=new LinearLayout(this);profile.setGravity(Gravity.CENTER_VERTICAL);avatarView=new ImageView(this);avatarView.setLayoutParams(new LinearLayout.LayoutParams(90,90));profile.addView(avatarView);avatarSymbol=label(avatar);avatarSymbol.setTextSize(30);profile.addView(avatarSymbol);setAvatarImage();profile.addView(button("📷 الصورة الشخصية",()->{Intent intent=new Intent(Intent.ACTION_GET_CONTENT);intent.setType("image/*");startActivityForResult(intent,PICK_AVATAR);}));profile.addView(button("🙂 رمز شخصي",()->chooseAvatar()));root.addView(profile);
  status=label("جارٍ الاتصال بالشبكة المحلية...");root.addView(status);
  EditText name=edit("الاسم",username);root.addView(name);root.addView(button("حفظ الاسم",()->{username=clean(name.getText().toString());getPreferences(0).edit().putString("name",username).apply();log("تم الحفظ");}));
  roomInput=edit("اسم الغرفة أو معرّف المستخدم","عام");root.addView(roomInput);
  root.addView(button("دخول الغرفة",()->join(roomInput.getText().toString())));
  LinearLayout actions=new LinearLayout(this);actions.setOrientation(0);actions.addView(button("🔍 تحديث البحث",()->refresh()));actions.addView(button("🏠 عرض الغرف",()->requestRooms()));actions.addView(button("📱 الأجهزة",()->requestUsers()));root.addView(actions);
  searchField=edit("بحث في الأجهزة أو الغرف","");root.addView(searchField);
  ScrollView directoryScroll=new ScrollView(this);directory=new LinearLayout(this);directory.setOrientation(1);directoryScroll.addView(directory);root.addView(directoryScroll,new LinearLayout.LayoutParams(-1,0,1));
  root.addView(button("🔎 بحث",()->renderDirectory()));
  if(admin){root.addView(button("إنشاء غرفة",()->{String r=clean(roomInput.getText().toString());if(!r.isEmpty()){rooms.add(r);knownRooms.add(r);broadcastDirectories();renderDirectory();log("تم إنشاء الغرفة "+r);}}));root.addView(button("حظر معرّف",()->ban(roomInput.getText().toString(),true)));root.addView(button("رفع الحظر",()->ban(roomInput.getText().toString(),false)));}
  else {ip=edit("IP المدير للاتصال اليدوي","");root.addView(ip);root.addView(button("اتصال يدوي",()->pool.execute(()->{try{connect(InetAddress.getByName(ip.getText().toString().trim()));}catch(Exception e){state("IP غير صالح");}})));root.addView(button("البحث عن المدير",this::discover));}
  ScrollView scroll=new ScrollView(this);messages=new LinearLayout(this);messages.setOrientation(1);scroll.addView(messages);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout composer=new LinearLayout(this);composer.setOrientation(0);draft=edit("رسالة أو /to 100gh نص","");composer.addView(draft,new LinearLayout.LayoutParams(0,-2,1));composer.addView(button("😊",()->emoji()));composer.addView(button("إرسال",this::send));root.addView(composer);
 }
 final Set<String> rooms=ConcurrentHashMap.newKeySet();
 void emoji(){String[] items={"😀","😂","🥰","😍","😎","😭","❤️","👍","🔥","🎉","🌹","🙏","🤝","💯","🚀","👏","😇","😴","👋","💙"};new AlertDialog.Builder(this).setTitle("الوجوه التعبيرية").setItems(items,(d,i)->draft.append(items[i])).show();}
 static String clean(String s){return s.replace('|',' ').replace('\n',' ').replace('\r',' ').trim();}
 void log(String s){runOnUiThread(()->{messages.addView(label(s));if(s.startsWith("[")||s.startsWith("خاص من"))notifyMessage(s);});}
 void state(String s){runOnUiThread(()->status.setText(s));}
 void startServer(){rooms.add("عام");pool.execute(()->{try{server=new ServerSocket(PORT);state("المدير جاهز على المنفذ "+PORT);pool.execute(this::discovery);while(active){Client c=new Client(server.accept());clients.add(c);pool.execute(()->handle(c));}}catch(Exception e){if(active)state("تعذر بدء الخادم: "+e.getMessage());}});}
 void discovery(){try(DatagramSocket udp=new DatagramSocket(DISCOVERY)){udp.setSoTimeout(1200);byte[] b=new byte[128];while(active){try{DatagramPacket p=new DatagramPacket(b,b.length);udp.receive(p);if("LANCHAT_DISCOVER_V2".equals(new String(b,0,p.getLength(),"UTF-8"))){byte[] reply="LANCHAT_ADMIN_V2".getBytes("UTF-8");udp.send(new DatagramPacket(reply,reply.length,p.getAddress(),p.getPort()));}}catch(SocketTimeoutException ignored){}}}catch(Exception e){if(active)log("UDP: "+e.getMessage());}}
 synchronized String id(String token){if(identities.containsKey(token))return identities.get(token);int i=100;while(identities.containsValue(i+"gh"))i++;String value=i+"gh";identities.put(token,value);return value;}
 void handle(Client c){try{String hello=c.reader.readLine();if(hello==null||!hello.startsWith("HELLO|"))return;String[] p=hello.split("\\|",3);if(p.length<3)return;c.token=clean(p[1]);c.name=clean(p[2]);if(blocked.contains(c.token)){c.send("ERROR|BLOCKED");return;}c.id=id(c.token);c.send("WELCOME|"+c.id+"|عام");broadcastDirectories();log("متصل: "+c.name+" ("+c.id+") "+c.socket.getInetAddress().getHostAddress());String line;while((line=c.reader.readLine())!=null){if(blocked.contains(c.token))break;if(line.startsWith("JOIN|")){String r=clean(line.substring(5));if(rooms.contains(r)){c.room=r;c.send("JOINED|"+r);}else c.send("ERROR|NO_ROOM");}else if(line.startsWith("MSG|")){String m=clean(line.substring(4));for(Client x:clients)if(x.room.equals(c.room))x.send("ROOM|"+c.room+"|"+c.id+"|"+c.name+"|"+m);log("["+c.room+"] "+c.name+": "+m);}else if(line.equals("LIST")){sendDirectories(c);}else if(line.startsWith("DM|")){String[] a=line.split("\\|",3);if(a.length==3){for(Client x:clients)if(x.id.equals(a[1]))x.send("PRIVATE|"+c.id+"|"+c.name+"|"+clean(a[2]));}}}}catch(Exception ignored){}finally{clients.remove(c);broadcastDirectories();try{c.socket.close();}catch(Exception ignored){}}}
 void ban(String id,boolean block){for(Map.Entry<String,String> entry:identities.entrySet())if(entry.getValue().equals(clean(id))){if(block){blocked.add(entry.getKey());for(Client c:clients)if(c.token.equals(entry.getKey()))try{c.socket.close();}catch(Exception ignored){}}else blocked.remove(entry.getKey());log((block?"حظر ":"رفع الحظر ")+id);return;}log("معرّف غير موجود");}
 void join(String r){r=clean(r);if(admin){if(rooms.contains(r)){room=r;state("الغرفة "+room);renderDirectory();}else log("أنشئ الغرفة أولاً");}else raw("JOIN|"+r);}
 void discover(){state("جارٍ البحث...");pool.execute(()->{try(DatagramSocket udp=new DatagramSocket()){udp.setBroadcast(true);udp.setSoTimeout(3000);byte[] q="LANCHAT_DISCOVER_V2".getBytes("UTF-8");udp.send(new DatagramPacket(q,q.length,InetAddress.getByName("255.255.255.255"),DISCOVERY));byte[] b=new byte[128];DatagramPacket p=new DatagramPacket(b,b.length);udp.receive(p);if("LANCHAT_ADMIN_V2".equals(new String(b,0,p.getLength(),"UTF-8")))connect(p.getAddress());}catch(Exception e){state("لم يُعثر على المدير؛ أدخل IP يدويًا");}});}
 void connect(InetAddress host){try{socket=new Socket();socket.connect(new InetSocketAddress(host,PORT),3500);output=new PrintWriter(new OutputStreamWriter(socket.getOutputStream(),"UTF-8"),true);output.println("HELLO|"+token+"|"+clean(username));state("متصل: "+host.getHostAddress());BufferedReader in=new BufferedReader(new InputStreamReader(socket.getInputStream(),"UTF-8"));String line;while((line=in.readLine())!=null){String[] a=line.split("\\|",5);if(a[0].equals("WELCOME")&&a.length>2){userId=a[1];room=a[2];state("🟢 متصل | المعرّف "+userId+" | الغرفة "+room);raw("LIST");}else if(a[0].equals("JOINED")&&a.length>1){room=a[1];state("🟢 الغرفة "+room);renderDirectory();}else if(a[0].equals("ROOMS")){knownRooms.clear();if(a.length>1)for(String r:a[1].split(","))if(!r.isEmpty())knownRooms.add(r);renderDirectory();}else if(a[0].equals("USERS")){peers.clear();if(a.length>1)for(String peer:a[1].split(",")){String[] parts=peer.split(":",2);if(parts.length==2)peers.put(parts[0],parts[1]);}renderDirectory();}else if(a[0].equals("ROOM")&&a.length>4)log("["+a[1]+"] "+a[3]+": "+a[4]);else if(a[0].equals("PRIVATE")&&a.length>3)log("خاص من "+a[2]+": "+a[3]);else log(line);}}catch(Exception e){state("انقطع الاتصال: "+e.getMessage());}}
 void raw(String s){pool.execute(()->{if(output!=null)output.println(s);else state("غير متصل");});}
 void send(){String s=clean(draft.getText().toString());if(s.isEmpty())return;draft.setText("");if(s.startsWith("/to ")){String[] a=s.split(" ",3);if(a.length==3){if(admin){for(Client c:clients)if(c.id.equals(a[1]))c.send("PRIVATE|admin|المدير|"+a[2]);}else raw("DM|"+a[1]+"|"+a[2]);log("خاص إلى "+a[1]+": "+a[2]);}return;}if(admin){log("المدير: "+s);for(Client c:clients)if(c.room.equals(room))c.send("ROOM|"+room+"|admin|المدير|"+s);}else raw("MSG|"+s);}

 void notifyMessage(String message){try{NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);String channel="lan_chat_messages";if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(new NotificationChannel(channel,"رسائل الشبكة المحلية",NotificationManager.IMPORTANCE_DEFAULT));Notification notification=new Notification.Builder(this,channel).setSmallIcon(android.R.drawable.ic_dialog_email).setContentTitle("LAN Chat 2027").setContentText(message).setAutoCancel(true).build();manager.notify((int)(System.currentTimeMillis()%100000),notification);}catch(Exception ignored){}}
 void refresh(){if(admin){broadcastDirectories();renderDirectory();}else{requestRooms();requestUsers();discover();}}
 void requestRooms(){if(admin)renderDirectory();else raw("LIST");}
 void requestUsers(){if(admin)renderDirectory();else raw("LIST");}
 void sendDirectories(Client c){c.send("ROOMS|"+String.join(",",rooms));List<String> users=new ArrayList<>();for(Client peer:clients)if(!peer.id.isEmpty())users.add(peer.id+":"+peer.name);c.send("USERS|"+String.join(",",users));}
 void broadcastDirectories(){for(Client c:clients)sendDirectories(c);runOnUiThread(this::renderDirectory);}
 void renderDirectory(){runOnUiThread(()->{if(directory==null)return;directory.removeAllViews();String filter=searchField==null?"":searchField.getText().toString().trim().toLowerCase(Locale.ROOT);directory.addView(label("🏠 الغرف المتاحة"));Collection<String> r=admin?rooms:knownRooms;for(String name:r)if(name.toLowerCase(Locale.ROOT).contains(filter))directory.addView(button("🚪 "+name+(name.equals(room)?" ✓":""),()->join(name)));directory.addView(label("📱 الأجهزة المتصلة"));if(admin){for(Client c:clients)if((c.name+" "+c.id).toLowerCase(Locale.ROOT).contains(filter))directory.addView(button("🟢 👤 "+c.name+" | "+c.id+" | "+c.socket.getInetAddress().getHostAddress(),()->{roomInput.setText(c.id);log("لإرسال خاص: /to "+c.id+" الرسالة");}));}else for(Map.Entry<String,String> e:peers.entrySet())if((e.getKey()+" "+e.getValue()).toLowerCase(Locale.ROOT).contains(filter))directory.addView(button("🟢 👤 "+e.getValue()+" | "+e.getKey(),()->{roomInput.setText(e.getKey());log("لإرسال خاص: /to "+e.getKey()+" الرسالة");}));directory.addView(label("الأجهزة غير المتصلة: لا تتوفر بياناتها دون سجل محفوظ."));});}
 void chooseAvatar(){String[] choices={"👤","👩","👨","🤖","🦊","🐱","🦁","🌹","⭐","💎"};new AlertDialog.Builder(this).setTitle("اختر رمز الصورة الشخصية").setItems(choices,(d,i)->{avatar=choices[i];getPreferences(0).edit().putString("avatar",avatar).apply();setAvatarImage();}).show();}
 void setAvatarImage(){if(avatarView==null)return;String image=getPreferences(0).getString("avatarUri","");if(!image.isEmpty())try{avatarView.setImageURI(Uri.parse(image));return;}catch(Exception ignored){}TextView placeholder=label(avatar);placeholder.setTextSize(34);avatarView.setImageDrawable(null);if(avatarSymbol!=null)avatarSymbol.setText(avatar);avatarView.setContentDescription(avatar);avatarView.setBackgroundColor(Color.rgb(210,230,248));}
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==PICK_AVATAR&&result==RESULT_OK&&data!=null&&data.getData()!=null){try{Uri uri=data.getData();InputStream in=getContentResolver().openInputStream(uri);Bitmap bitmap=BitmapFactory.decodeStream(in);if(in!=null)in.close();if(bitmap!=null){File file=new File(getFilesDir(),"avatar.png");FileOutputStream out=new FileOutputStream(file);bitmap.compress(Bitmap.CompressFormat.PNG,90,out);out.close();avatarView.setImageBitmap(bitmap);if(avatarSymbol!=null)avatarSymbol.setText("");getPreferences(0).edit().putString("avatarUri",Uri.fromFile(file).toString()).apply();log("تم حفظ الصورة الشخصية محليًا");}}catch(Exception e){log("تعذر قراءة الصورة: "+e.getMessage());}}}
 @Override public void onDestroy(){active=false;try{if(server!=null)server.close();if(socket!=null)socket.close();for(Client c:clients)c.socket.close();}catch(Exception ignored){}pool.shutdownNow();super.onDestroy();}
}
