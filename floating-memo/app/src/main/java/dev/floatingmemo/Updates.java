package dev.floatingmemo;
import android.app.*;import android.content.*;import android.content.pm.*;import android.net.Uri;import android.os.*;import android.provider.Settings;import org.json.*;import java.io.*;import java.net.*;import java.security.*;
final class Updates {
 static final String ROOT="https://raw.githubusercontent.com/trimngo/fastnotes/floating-memo-updates/";
 static final long MAX=40L*1024*1024;final Activity a;
 Updates(Activity a){this.a=a;}
 void ui(Runnable r){a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed())r.run();});}
 void error(Throwable t){android.util.Log.w("FloatingMemo","Update failed",t);ui(()->new AlertDialog.Builder(a).setTitle("Update unavailable").setMessage(t.getMessage()==null?"Try again later.":t.getMessage()).setPositiveButton("OK",null).show());}
 HttpURLConnection connect(String path)throws Exception{HttpURLConnection c=(HttpURLConnection)new URL(ROOT+path+"?t="+System.currentTimeMillis()).openConnection();c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setUseCaches(false);c.setInstanceFollowRedirects(false);if(c.getResponseCode()!=200){int code=c.getResponseCode();c.disconnect();throw new IOException("Update server returned "+code);}return c;}
 int installed()throws Exception{return a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionCode;}
 void check(){ProgressDialog progress=ProgressDialog.show(a,"Updates","Checking…",true,false);
 new Thread(()->{try{HttpURLConnection c=connect("latest.json");JSONObject j;try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>16384)throw new IOException("Invalid metadata");out.write(b,0,n);}j=new JSONObject(out.toString("UTF-8"));}finally{c.disconnect();}
 int v=j.getInt("versionCode");String name=j.getString("versionName"),hash=j.getString("sha256"),file=j.getString("file");long size=j.getLong("size");
 if(!hash.matches("[a-f0-9]{64}")||!file.equals("FloatingMemo-"+v+".apk")||size<=0||size>MAX)throw new IOException("Invalid metadata");
 boolean newer=v>installed();ui(()->{progress.dismiss();if(!newer){new AlertDialog.Builder(a).setMessage("You're up to date.").setPositiveButton("OK",null).show();return;}new AlertDialog.Builder(a).setTitle("Floating Memo "+name).setMessage("Download and install this update?").setNegativeButton("Cancel",null).setPositiveButton("Download & install",(d,w)->download(v,hash,file,size)).show();});
 }catch(Throwable e){ui(progress::dismiss);error(e);}},"Memo-update-check").start();}
 void download(int version,String hash,String file,long size){ProgressDialog progress=ProgressDialog.show(a,"Updates","Downloading verified APK…",true,false);
 new Thread(()->{File target=new File(a.getCacheDir(),"memo-update.apk"),tmp=new File(a.getCacheDir(),"memo-update.part");try{HttpURLConnection c=connect(file);MessageDigest md=MessageDigest.getInstance("SHA-256");long total=0;
 try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){total+=n;if(total>MAX||total>size)throw new IOException("Unexpected APK size");md.update(b,0,n);out.write(b,0,n);}out.getFD().sync();}finally{c.disconnect();}
 StringBuilder hex=new StringBuilder();for(byte x:md.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",x&255));if(total!=size||!hex.toString().equals(hash))throw new IOException("APK checksum mismatch");
 verify(tmp,version);if(target.exists()&&!target.delete())throw new IOException("Cannot replace cached update");if(!tmp.renameTo(target))throw new IOException("Cannot save APK");ui(()->{progress.dismiss();install();});
 }catch(Throwable e){tmp.delete();ui(progress::dismiss);error(e);}},"Memo-update-download").start();}
 void verify(File f,int version)throws Exception{PackageManager pm=a.getPackageManager();int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;PackageInfo c=pm.getPackageArchiveInfo(f.getAbsolutePath(),flags),p=pm.getPackageInfo(a.getPackageName(),flags);
 if(c==null||!a.getPackageName().equals(c.packageName)||c.versionCode!=version||version<=p.versionCode)throw new SecurityException("Wrong app or version");
 android.content.pm.Signature[] x=Build.VERSION.SDK_INT>=28?c.signingInfo.getApkContentsSigners():c.signatures,y=Build.VERSION.SDK_INT>=28?p.signingInfo.getApkContentsSigners():p.signatures;
 if(x==null||y==null||x.length!=1||y.length!=1||!x[0].equals(y[0]))throw new SecurityException("Signing key differs. Do not uninstall if you have notes.");}
 void install(){if(!a.getPackageManager().canRequestPackageInstalls()){new AlertDialog.Builder(a).setTitle("Allow updates").setMessage("Allow Floating Memo to install apps, then return and tap Install downloaded update.").setPositiveButton("Settings",(d,w)->a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())))).setNegativeButton("Cancel",null).show();return;}try{a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://dev.floatingmemo.updates/apk"),"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Throwable e){error(e);}}
 void resumeInstall(){new Thread(()->{try{File f=new File(a.getCacheDir(),"memo-update.apk");if(!f.isFile())throw new IOException("No downloaded update");PackageInfo p=a.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),0);if(p==null)throw new IOException("Invalid APK");verify(f,p.versionCode);ui(this::install);}catch(Throwable e){error(e);}},"Memo-update-verify").start();}
}
