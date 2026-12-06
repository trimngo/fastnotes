package dev.floatingmemo;
import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
final class MemoStore {
 static final class Point { final float x,y,p; Point(float x,float y,float p){this.x=x;this.y=y;this.p=p;} }
 static final class Stroke { final ArrayList<Point> points=new ArrayList<>(); }
 static final class Note { final ArrayList<Stroke> strokes=new ArrayList<>(); }
 final ArrayList<Note> notes=new ArrayList<>(); int index; final AtomicFile file; boolean readable=true; boolean legacyNormalized;
 MemoStore(Context c){file=new AtomicFile(new File(c.getFilesDir(),"memos.json"));try{JSONObject root=new JSONObject(new String(file.readFully(),StandardCharsets.UTF_8));legacyNormalized=! "fixed-pixels-v1".equals(root.optString("coordinates"));JSONArray all=root.getJSONArray("notes");for(int n=0;n<all.length();n++){Note note=new Note();JSONArray ss=all.getJSONArray(n);for(int s=0;s<ss.length();s++){Stroke stroke=new Stroke();JSONArray ps=ss.getJSONArray(s);for(int p=0;p<ps.length();p++){JSONArray a=ps.getJSONArray(p);stroke.points.add(new Point((float)a.getDouble(0),(float)a.getDouble(1),(float)a.getDouble(2)));}if(!stroke.points.isEmpty())note.strokes.add(stroke);}notes.add(note);}index=root.optInt("index",0);}catch(FileNotFoundException e){}catch(Exception e){readable=false;legacyNormalized=false;notes.clear();android.util.Log.e("FloatingMemo","Existing notes unreadable; will not overwrite",e);}if(notes.isEmpty())notes.add(new Note());index=Math.max(0,Math.min(index,notes.size()-1));}
 Note current(){return notes.get(index);}
 // Convert legacy notes once before any drawing or save, using the initial viewport.
 // Original historical creation sizes were not recorded by previous versions.
 boolean migrateLegacy(int width,int height){
  if(!legacyNormalized||width<=0||height<=0)return false;
  for(Note note:notes)for(Stroke stroke:note.strokes)
   for(int i=0;i<stroke.points.size();i++){Point p=stroke.points.get(i);stroke.points.set(i,new Point(p.x*width,p.y*height,p.p));}
  legacyNormalized=false;return true;
 }
 private boolean write(List<List<Stroke>> snapshot,int selected){if(!readable)return false;FileOutputStream out=null;try{JSONArray all=new JSONArray();for(List<Stroke> note:snapshot){JSONArray ss=new JSONArray();for(Stroke stroke:note){JSONArray ps=new JSONArray();for(Point p:stroke.points)ps.put(new JSONArray().put(p.x).put(p.y).put(p.p));ss.put(ps);}all.put(ss);}JSONObject root=new JSONObject().put("coordinates","fixed-pixels-v1").put("index",selected).put("notes",all);out=file.startWrite();out.write(root.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);return true;}catch(Exception e){if(out!=null)file.failWrite(out);android.util.Log.e("FloatingMemo","Save failed",e);return false;}}
 // Completed strokes are immutable after being added. Only list structure is copied on UI.
 private final ExecutorService writer=Executors.newSingleThreadExecutor();
 private final Object queueLock=new Object();
 private static final class SaveJob {
  final List<List<Stroke>> snapshot; final int selected; final Consumer<Boolean> callback;
  SaveJob(List<List<Stroke>> s,int i,Consumer<Boolean> c){snapshot=s;selected=i;callback=c;}
 }
 private SaveJob pending; private boolean draining,closed;
 void saveAsync(Consumer<Boolean> callback){
  if(legacyNormalized)return; // Never serialize old coordinates as fixed pixels.
  ArrayList<List<Stroke>> snapshot=new ArrayList<>();
  for(Note n:notes)snapshot.add(new ArrayList<>(n.strokes));
  synchronized(queueLock){
   if(closed){callback.accept(false);return;}
   pending=new SaveJob(snapshot,index,callback);
   if(!draining){draining=true;writer.execute(this::drain);}
  }
 }
 private void drain(){
  while(true){SaveJob j;
   synchronized(queueLock){j=pending;pending=null;if(j==null){draining=false;return;}}
   boolean ok=write(j.snapshot,j.selected);j.callback.accept(ok);
  }
 }
 void close(){synchronized(queueLock){closed=true;writer.shutdown();}}
}
