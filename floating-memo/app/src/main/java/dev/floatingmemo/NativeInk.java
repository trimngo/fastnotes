package dev.floatingmemo;
import android.graphics.*;
import android.os.*;
import android.view.*;
import java.lang.reflect.*;
import java.util.*;
/** Native ENote calls are serialized on a process-wide worker, never on UI or the OEM callback thread. */
final class NativeInk {
 static final HandlerThread THREAD;
 static final Handler WORK;
 static volatile boolean poisoned;
 static {THREAD=new HandlerThread("Memo-ENote",android.os.Process.THREAD_PRIORITY_DISPLAY);THREAD.start();WORK=new Handler(THREAD.getLooper());}
 final MemoService service; volatile boolean active;
 private Session current;
 NativeInk(MemoService s){service=s;}
 void start(MemoService.Ink view){
  if(poisoned){service.mode.setText("Fast: reboot");return;}
  if(current!=null||view.pointer!=-1||view.bitmap==null)return;
  int[] xy=new int[2];view.getLocationOnScreen(xy);
  Bitmap visible=view.viewportSnapshot();if(visible==null)return;
  Session q=new Session(visible,service.store.current(),xy[0],xy[1],service.getResources().getConfiguration().orientation,service.dp(8),service.dp(1),service.dp(3));
  current=q;service.mode.setText("Fast: starting");q.waitSince=SystemClock.uptimeMillis();
  WORK.post(q::open);service.handler.postDelayed(q.watch,500);
 }
 void stop(){Session q=current;current=null;active=false;if(q!=null){q.accepting=false;q.waitSince=SystemClock.uptimeMillis();WORK.post(q::close);service.handler.postDelayed(q.watch,500);}}
 void show(Session q,String label){service.handler.post(()->{if(current==q&&service.mode!=null)service.mode.setText(label);});}
 final class Session {
  final MemoStore.Note note;final int left,top,w,h,orientation,pad,minWidth,extraWidth;
  final Bitmap foreground,background;final Canvas canvas;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
  final Object queueLock=new Object();final ArrayDeque<Sample> queue=new ArrayDeque<>();
  volatile boolean accepting=true,closed=false,opened=false;volatile long callSince,waitSince;boolean scheduled,overflow,contactQueued,contactDown;
  Object api,listener;Method[] methods;Integer oldMode;MemoStore.Stroke stroke;
  Session(Bitmap bitmap,MemoStore.Note n,int x,int y,int o,int p,int mn,int ex){foreground=bitmap;background=bitmap.copy(Bitmap.Config.ARGB_8888,true);canvas=new Canvas(foreground);note=n;left=x;top=y;w=bitmap.getWidth();h=bitmap.getHeight();orientation=o;pad=p;minWidth=mn;extraWidth=ex;paint.setColor(Color.BLACK);paint.setStrokeCap(Paint.Cap.ROUND);}
  final Runnable watch=new Runnable(){public void run(){
   if(closed)return;long now=SystemClock.uptimeMillis();long c=callSince,b=waitSince;
   if((c>0&&now-c>2500)||(b>0&&now-b>4000)){
    poisoned=true;accepting=false;active=false;Diagnostics.nativeStatus="firmware timeout";
    if(current==Session.this)current=null;
    if(service.mode!=null)service.mode.setText("Fast: reboot");
    android.util.Log.e("FloatingMemo","Native firmware timeout; reboot may be required");
    WORK.post(Session.this::close);return;
   }
   service.handler.postDelayed(this,500);
  }};
  Object call(String name,Object... a)throws Exception{
   callSince=SystemClock.uptimeMillis();long started=callSince;Diagnostics.nativeCalls++;
   try{for(Method m:methods){if(!m.getName().equals(name)||m.getParameterCount()!=a.length)continue;Class<?>[] types=m.getParameterTypes();boolean ok=true;for(int i=0;i<a.length;i++){Class<?> t=types[i];Object v=a[i];if(v==null?t.isPrimitive():t==int.class?!(v instanceof Integer):t==boolean.class?!(v instanceof Boolean):!t.isInstance(v)){ok=false;break;}}if(ok){Object r=m.invoke(api,a);if(Boolean.FALSE.equals(r))throw new IllegalStateException(name+" rejected");return r;}}throw new NoSuchMethodException(name);}finally{long elapsed=SystemClock.uptimeMillis()-started;Diagnostics.maxCallMs=Math.max(Diagnostics.maxCallMs,elapsed);if(elapsed>100)Diagnostics.slowCalls++;callSince=0;}
  }
  Object opt(String n,Object... a){try{return call(n,a);}catch(Throwable t){return null;}}
  void open(){
   if(!accepting||poisoned){close();return;}
   try{
    callSince=SystemClock.uptimeMillis();Class<?> type=Class.forName("android.os.enote.ENoteSetting");api=type.getMethod("getInstance").invoke(null);methods=type.getMethods();callSince=0;
    opt("setApplicationContext",service.getApplicationContext());Object old=opt("getPictureMode");oldMode=old instanceof Integer?(Integer)old:null;
    call("setWritingJavaBitmap",foreground,orientation,left,top);call("setWritingJavaBackgroundBitmap",background,orientation,left,top);
    opt("setWritingInputJumpPointCount",1);opt("setRenderWritingDelayCount",0);
    Class<?> iface=null;for(Method m:methods)if(m.getName().equals("setWritingInputlistener")&&m.getParameterCount()==1&&m.getParameterTypes()[0].isInterface())iface=m.getParameterTypes()[0];if(iface==null)throw new NoSuchMethodException("input listener");
    listener=Proxy.newProxyInstance(iface.getClassLoader(),new Class<?>[]{iface},(proxy,m,args)->{switch(m.getName()){case "hashCode":return System.identityHashCode(proxy);case "equals":return proxy==args[0];case "toString":return "Memo native listener";case "onInput":if(args!=null&&args.length==8)enqueue(args);return null;default:return null;}});
    call("setWritingInputlistener",listener);call("setWritingEnabled",true);if(oldMode!=null&&(oldMode>=0&&oldMode<=4||oldMode==17))opt("setPictureMode",4);
    waitSince=0;opened=true;
    service.handler.post(()->{if(current==this&&accepting&&!poisoned){active=true;Diagnostics.nativeStatus="active";service.mode.setText("Fast: ON");}});
    if(!accepting)close();
   }catch(Throwable t){callSince=0;android.util.Log.w("FloatingMemo","Native start failed",t);failed();}
  }
  void enqueue(Object[] a){
   if(!accepting||!opened)return;
   int tool=((Number)a[4]).intValue();if(tool!=MotionEvent.TOOL_TYPE_STYLUS)return;
   Sample s=new Sample(((Number)a[0]).floatValue()-left,((Number)a[1]).floatValue()-top,((Number)a[2]).intValue(),((Number)a[5]).intValue());
   synchronized(queueLock){
    if(!accepting)return;
    // Hover is never pen contact, even if the firmware reports nonzero pressure.
    // Keep just the first hover after a DOWN as a non-droppable lift boundary.
    if(s.action==MotionEvent.ACTION_HOVER_ENTER||s.action==MotionEvent.ACTION_HOVER_MOVE||s.action==MotionEvent.ACTION_HOVER_EXIT){
     if(!contactQueued)return;
     contactQueued=false;
     s=new Sample(s.x,s.y,0,MotionEvent.ACTION_CANCEL);
    }else if(s.action==MotionEvent.ACTION_DOWN)contactQueued=true;
    else if(s.action==MotionEvent.ACTION_UP||s.action==MotionEvent.ACTION_CANCEL){if(!contactQueued)return;contactQueued=false;}
    else if(s.action!=MotionEvent.ACTION_MOVE||!contactQueued)return;
    if(queue.size()>=96&&s.action==MotionEvent.ACTION_MOVE){
      Sample tail=queue.peekLast();if(tail!=null&&tail.action==MotionEvent.ACTION_MOVE){queue.removeLast();Diagnostics.queueDrops++;}else {Diagnostics.queueDrops++;return;}
    }
    if(queue.size()>=128){overflow=true;accepting=false;Diagnostics.queueDrops++;}
    else queue.addLast(s);
    if(!scheduled){scheduled=true;WORK.post(this::drain);}
   }
  }
  void drain(){
   try{
    for(int i=0;i<24;i++){
     Sample s; synchronized(queueLock){s=queue.pollFirst();if(s==null)break;}
     if(closed)return;receive(s);
    }
    synchronized(queueLock){if(overflow){queue.clear();scheduled=false;}else if(!queue.isEmpty()){WORK.post(this::drain);return;}else scheduled=false;}
    if(overflow){android.util.Log.w("FloatingMemo","Native input queue overflow");failed();}
   }catch(Throwable t){android.util.Log.w("FloatingMemo","Native render failed",t);failed();}
  }
  void receive(Sample s)throws Exception{
   int action=s.action;float x=s.x,y=s.y;boolean inside=x>=0&&y>=0&&x<w&&y<h;float p=Math.max(0,Math.min(1,(s.raw-410f)/3686f));
   // Explicit DOWN arms contact; a positive-pressure DOWN or subsequent MOVE
   // can begin ink. A zero-pressure lift or hover never adds a point.
   if(action==MotionEvent.ACTION_DOWN){finish();contactDown=inside;if(contactDown&&s.raw>0)begin(x,y,p);}
   else if(action==MotionEvent.ACTION_MOVE&&contactDown){
    if(!inside||(s.raw<=0&&stroke!=null)){contactDown=false;finish();}
    else if(s.raw>0){if(stroke==null)begin(x,y,p);else append(x,y,p);}
   }
   else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||
           action==MotionEvent.ACTION_HOVER_ENTER||action==MotionEvent.ACTION_HOVER_MOVE||action==MotionEvent.ACTION_HOVER_EXIT){contactDown=false;finish();}
  }
  void begin(float x,float y,float p)throws Exception{
   stroke=new MemoStore.Stroke();call("onWritingStart");call("setWritingJavaBitmap",foreground,orientation,left,top);append(x,y,p);
  }
  void append(float x,float y,float p)throws Exception{
   MemoStore.Point b=new MemoStore.Point(x,y,p),a=stroke.points.isEmpty()?b:stroke.points.get(stroke.points.size()-1);stroke.points.add(b);
   float ax=a.x,ay=a.y;paint.setStrokeWidth(minWidth+extraWidth*(float)(Math.log1p(3*p)/Math.log(4)));
   if(ax==x&&ay==y)canvas.drawCircle(x,y,paint.getStrokeWidth()/2,paint);else canvas.drawLine(ax,ay,x,y,paint);
   Rect r=new Rect((int)Math.min(ax,x)-pad,(int)Math.min(ay,y)-pad,(int)Math.max(ax,x)+pad+1,(int)Math.max(ay,y)+pad+1);
   if(r.intersect(0,0,w,h)){r.offset(left,top);call("renderWriting",r);}
  }
  void finish(){
   if(stroke==null)return;MemoStore.Stroke done=stroke;stroke=null;Diagnostics.strokes++;
   service.handler.post(()->service.nativeStroke(note,done));
   if(api!=null){Canvas c=new Canvas(background);c.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);c.drawBitmap(foreground,0,0,null);opt("setWritingJavaBackgroundBitmap",background,orientation,left,top);opt("onWritingEnd");}
  }
  void failed(){accepting=false;Diagnostics.nativeStatus="failed";service.handler.post(()->{if(current==this){current=null;active=false;service.mode.setText("Fast: failed");}});close();}
  void close(){
   if(closed)return;accepting=false;
   synchronized(queueLock){queue.clear();}
   try{finish();if(api!=null&&methods!=null){opt("setWritingInputlistener",(Object)null);opt("setWritingEnabled",false);opt("onWritingEnd");opt("releaseWritingJavaBitmap");opt("releaseWritingJavaBackgroundBitmap");if(oldMode!=null&&Integer.valueOf(4).equals(opt("getPictureMode")))opt("setPictureMode",oldMode);}}finally{closed=true;waitSince=0;callSince=0;service.handler.removeCallbacks(watch);api=null;listener=null;methods=null;}
  }
 }
 static final class Sample {final float x,y;final int raw,action;Sample(float x,float y,int p,int a){this.x=x;this.y=y;raw=p;action=a;}}
}
