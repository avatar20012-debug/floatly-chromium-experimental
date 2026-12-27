package com.pally.floatinginst;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** DownloadManager-backed downloads with durable app-side metadata. */
public final class SystemDownloads {
    public static final String RUNNING="RUNNING", QUEUED="QUEUED", PAUSED="PAUSED", FAILED="FAILED", CANCELLED="CANCELLED", DONE="DONE";
    private static final String PREFS="system_downloads", KEY="records";
    private static volatile SystemDownloads instance;
    private final Context app;
    private final DownloadManager manager;
    private final android.content.SharedPreferences prefs;

    public static final class Item {
        public long id; public String url, fileName, mimeType, status, message, userAgent, referer, contentDisposition; public long downloadedBytes,totalBytes,downloadManagerId,createdAt; public Uri contentUri;
        Item copy(){ Item n=new Item(); n.id=id;n.url=url;n.fileName=fileName;n.mimeType=mimeType;n.status=status;n.message=message;n.userAgent=userAgent;n.referer=referer;n.contentDisposition=contentDisposition;n.downloadedBytes=downloadedBytes;n.totalBytes=totalBytes;n.downloadManagerId=downloadManagerId;n.createdAt=createdAt;n.contentUri=contentUri;return n; }
    }
    private SystemDownloads(Context context){ app=context.getApplicationContext(); manager=(DownloadManager)app.getSystemService(Context.DOWNLOAD_SERVICE); prefs=app.getSharedPreferences(PREFS,Context.MODE_PRIVATE); }
    public static SystemDownloads getInstance(Context c){ if(instance==null)synchronized(SystemDownloads.class){if(instance==null)instance=new SystemDownloads(c);} return instance; }

    public void enqueue(String url,String userAgent,String contentDisposition,String mimeType,String referer){
        if(url==null||url.trim().isEmpty())return;
        if(Build.VERSION.SDK_INT<=28 && app.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            ActivityBridge.requestPermissions(app,new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, grants->{ Boolean ok=grants.get(android.Manifest.permission.WRITE_EXTERNAL_STORAGE); if(Boolean.TRUE.equals(ok)) enqueueNow(url,userAgent,contentDisposition,mimeType,referer); else addDenied(url,contentDisposition,mimeType); }); return;
        }
        enqueueNow(url,userAgent,contentDisposition,mimeType,referer);
    }
    private synchronized void enqueueNow(String url,String ua,String disposition,String mime,String referer){
        try {
            JSONArray all=load(); String name=DownloadNames.resolve(url,disposition,mime);
            Set<String> taken=new HashSet<>(); for(int i=0;i<all.length();i++){JSONObject o=all.optJSONObject(i); if(o!=null && !CANCELLED.equals(o.optString("status")))taken.add(o.optString("fileName"));}
            File dir=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            name=DownloadNames.nextUniqueName(name,candidate->taken.contains(candidate)||new File(dir,candidate).exists());
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url)); r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
            int visibility=DownloadManager.Request.VISIBILITY_VISIBLE;
            if(Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) visibility=DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED;
            r.setNotificationVisibility(visibility);
            r.setTitle(name); if(mime!=null&&!mime.trim().isEmpty())r.setMimeType(mime);
            if(ua!=null&&!ua.isEmpty())r.addRequestHeader("User-Agent",ua); if(referer!=null&&!referer.isEmpty())r.addRequestHeader("Referer",referer);
            String cookie=CookieManager.getInstance().getCookie(url); if(cookie!=null&&!cookie.isEmpty())r.addRequestHeader("Cookie",cookie);
            long dm=manager.enqueue(r); JSONObject o=new JSONObject(); long id=System.currentTimeMillis(); while(find(all,id)>=0)id++;
            o.put("id",id);o.put("url",url);o.put("fileName",name);o.put("mimeType",mime==null?"application/octet-stream":mime);o.put("contentDisposition",disposition==null?"":disposition);o.put("userAgent",ua==null?"":ua);o.put("referer",referer==null?"":referer);o.put("status",QUEUED);o.put("message","");o.put("downloadedBytes",0);o.put("totalBytes",-1);o.put("downloadManagerId",dm);o.put("createdAt",System.currentTimeMillis());all.put(o);save(all);
        }catch(Exception ignored){}
    }
    private synchronized void addDenied(String url,String disposition,String mime){try{JSONArray a=load();JSONObject o=new JSONObject();long id=System.currentTimeMillis();while(find(a,id)>=0)id++;o.put("id",id);o.put("url",url);o.put("fileName",DownloadNames.resolve(url,disposition,mime));o.put("mimeType",mime==null?"application/octet-stream":mime);o.put("status",FAILED);o.put("message","Storage permission denied");o.put("downloadedBytes",0);o.put("totalBytes",-1);o.put("downloadManagerId",-1);o.put("createdAt",System.currentTimeMillis());a.put(o);save(a);}catch(Exception ignored){}}
    public synchronized List<Item> listSnapshot(){JSONArray a=load();List<Item> out=new ArrayList<>();boolean dirty=false;for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o==null)continue;Item x=from(o);if(x.downloadManagerId>=0){try(Cursor c=manager.query(new DownloadManager.Query().setFilterById(x.downloadManagerId))){if(c!=null&&c.moveToFirst()){int s=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));x.downloadedBytes=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));x.totalBytes=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));if(s==DownloadManager.STATUS_PENDING)x.status=QUEUED;else if(s==DownloadManager.STATUS_RUNNING)x.status=RUNNING;else if(s==DownloadManager.STATUS_PAUSED)x.status=PAUSED;else if(s==DownloadManager.STATUS_SUCCESSFUL){x.status=DONE;x.contentUri=manager.getUriForDownloadedFile(x.downloadManagerId);}else if(s==DownloadManager.STATUS_FAILED){x.status=FAILED;int reason=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));x.message="Download failed ("+reason+")";}update(o,x);dirty=true;}else if(!PAUSED.equals(x.status)&&!CANCELLED.equals(x.status)&&!FAILED.equals(x.status)){x.status=FAILED;x.message="Download request unavailable";update(o,x);dirty=true;}}catch(Exception ignored){}}
        out.add(x);}
        if(dirty)save(a);Collections.sort(out,(l,r)->Long.compare(r.createdAt,l.createdAt));return out;}
    public Item completedItemByManagerId(long downloadManagerId){for(Item x:listSnapshot())if(x.downloadManagerId==downloadManagerId&&DONE.equals(x.status)&&x.contentUri!=null)return x;return null;}
    public synchronized void pause(long id){Item x=get(id);if(x==null)return;if(x.downloadManagerId>=0)manager.remove(x.downloadManagerId);x.downloadManagerId=-1;x.status=PAUSED;x.message=app.getString(R.string.download_resume_from_start);x.downloadedBytes=0;x.totalBytes=-1;put(x);}
    /** DownloadManager exposes no public pause/resume API: resume re-enqueues from byte zero, never partial continuation. */
    public synchronized void resume(long id){retry(id);}
    public synchronized void retry(long id){Item x=get(id);if(x==null)return;if(x.downloadManagerId>=0)manager.remove(x.downloadManagerId);x.downloadManagerId=-1;put(x);enqueueNow(x.url,x.userAgent,x.contentDisposition,x.mimeType,x.referer);remove(id);}
    public synchronized void cancel(long id){Item x=get(id);if(x==null)return;if(x.downloadManagerId>=0)manager.remove(x.downloadManagerId);x.downloadManagerId=-1;x.status=CANCELLED;x.message="Cancelled";put(x);}
    public synchronized void remove(long id){JSONArray a=load();for(int i=a.length()-1;i>=0;i--){JSONObject o=a.optJSONObject(i);if(o!=null&&o.optLong("id")==id){long dm=o.optLong("downloadManagerId",-1);if(dm>=0)manager.remove(dm);a.remove(i);}}save(a);}
    public void openFile(Context context,Item item,Runnable beforeLaunch){handoff(context,item,beforeLaunch,false);}
    public void share(Context context,Item item,Runnable beforeLaunch){handoff(context,item,beforeLaunch,true);}
    private void handoff(Context c,Item item,Runnable before,boolean share){if(item==null)return;Uri u=item.contentUri;if(u==null&&item.downloadManagerId>=0)u=manager.getUriForDownloadedFile(item.downloadManagerId);if(u==null){File f=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),item.fileName);if(f.exists())u=DownloadFileProvider.uriForFile(app.getPackageName(),f);}if(u==null)return;try{Intent i=new Intent(share?Intent.ACTION_SEND:Intent.ACTION_VIEW);i.setDataAndType(u,item.mimeType==null?"*/*":item.mimeType);if(share)i.putExtra(Intent.EXTRA_STREAM,u);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);Intent chooser=Intent.createChooser(i,share?"Share download":"Open download");chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);if(before!=null)before.run();c.startActivity(chooser);}catch(Exception ignored){}}
    public void openDownloadsFolder(Context c){try{Intent i=new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);c.startActivity(i);}catch(Exception e){try{Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(Uri.parse("content://downloads/my_downloads"),"resource/folder");i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);c.startActivity(i);}catch(Exception ignored){}}}
    public int activeCount(){int n=0;for(Item i:listSnapshot())if(RUNNING.equals(i.status)||QUEUED.equals(i.status))n++;return n;}
    public int overallActiveProgress(){long done=0,total=0;for(Item i:listSnapshot())if(RUNNING.equals(i.status)||QUEUED.equals(i.status)){done+=Math.max(0,i.downloadedBytes);if(i.totalBytes>0)total+=i.totalBytes;}return total>0?(int)Math.min(100,done*100/total):0;}

    private Item get(long id){for(Item x:listSnapshot())if(x.id==id)return x;return null;}
    private void put(Item x){JSONArray a=load();int n=find(a,x.id);JSONObject o=toJson(x);try{if(n>=0)a.put(n,o);else a.put(o);save(a);}catch(Exception ignored){}}
    private JSONArray load(){try{return new JSONArray(prefs.getString(KEY,"[]"));}catch(Exception e){return new JSONArray();}}
    private void save(JSONArray a){prefs.edit().putString(KEY,a.toString()).apply();}
    private static int find(JSONArray a,long id){for(int i=0;i<a.length();i++){JSONObject o=a.optJSONObject(i);if(o!=null&&o.optLong("id")==id)return i;}return -1;}
    private static Item from(JSONObject o){Item x=new Item();x.id=o.optLong("id");x.url=o.optString("url");x.fileName=o.optString("fileName");x.mimeType=o.optString("mimeType");x.contentDisposition=o.optString("contentDisposition","");x.userAgent=o.optString("userAgent","");x.referer=o.optString("referer","");x.status=o.optString("status");x.message=o.optString("message");x.downloadedBytes=o.optLong("downloadedBytes");x.totalBytes=o.optLong("totalBytes",-1);x.downloadManagerId=o.optLong("downloadManagerId",-1);x.createdAt=o.optLong("createdAt");return x;}
    private static JSONObject toJson(Item x){JSONObject o=new JSONObject();try{o.put("id",x.id);o.put("url",x.url);o.put("fileName",x.fileName);o.put("mimeType",x.mimeType);o.put("contentDisposition",x.contentDisposition);o.put("userAgent",x.userAgent);o.put("referer",x.referer);o.put("status",x.status);o.put("message",x.message);o.put("downloadedBytes",x.downloadedBytes);o.put("totalBytes",x.totalBytes);o.put("downloadManagerId",x.downloadManagerId);o.put("createdAt",x.createdAt);}catch(Exception ignored){}return o;}
    private static void update(JSONObject o,Item x){try{o.put("status",x.status);o.put("message",x.message);o.put("downloadedBytes",x.downloadedBytes);o.put("totalBytes",x.totalBytes);}catch(Exception ignored){}}
}
