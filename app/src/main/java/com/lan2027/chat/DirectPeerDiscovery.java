package com.lan2027.chat;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/** Discovers nearby Wi-Fi Direct devices; discovery does not bypass captive-portal authentication. */
final class DirectPeerDiscovery {
 private final Activity activity;
 private final WifiP2pManager manager;
 private final WifiP2pManager.Channel channel;
 final Map<String,String> nearby = new ConcurrentHashMap<>();
 private boolean registered;
 private final BroadcastReceiver receiver = new BroadcastReceiver() {
  @Override public void onReceive(Context c, Intent intent) {
   if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(intent.getAction())) refresh();
  }
 };
 DirectPeerDiscovery(Activity activity) {
  this.activity=activity;
  manager=(WifiP2pManager)activity.getSystemService(Context.WIFI_P2P_SERVICE);
  channel=manager==null?null:manager.initialize(activity,activity.getMainLooper(),()->{});
 }
 private boolean permitted() {
  if (Build.VERSION.SDK_INT>=33) return activity.checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)==PackageManager.PERMISSION_GRANTED;
  return activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
 }
 void start() {
  if(manager==null||channel==null||!permitted())return;
  if(!registered) {
   IntentFilter f=new IntentFilter();
   f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
   activity.registerReceiver(receiver,f);
   registered=true;
  }
  manager.discoverPeers(channel,new WifiP2pManager.ActionListener() {
   public void onSuccess(){refresh();}
   public void onFailure(int reason){}
  });
 }
 void refresh(){
  if(manager==null||channel==null||!permitted())return;
  manager.requestPeers(channel,(WifiP2pDeviceList list)->{
   nearby.clear();
   for(WifiP2pDevice device:list.getDeviceList())
    if(device.deviceAddress!=null)nearby.put(device.deviceAddress,device.deviceName==null?"Wi-Fi Direct":device.deviceName);
  });
 }
 void stop(){
  if(registered){try{activity.unregisterReceiver(receiver);}catch(Exception ignored){}registered=false;}
  if(manager!=null&&channel!=null)manager.stopPeerDiscovery(channel,new WifiP2pManager.ActionListener(){
   public void onSuccess(){} public void onFailure(int reason){}
  });
 }
}
