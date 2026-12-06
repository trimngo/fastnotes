package dev.floatingmemo;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;
public class MemoService extends Service {
 WindowManager wm; WindowManager.LayoutParams p; FrameLayout root; LinearLayout panel,toolbar,footer; Ink ink; TextView title,status,mode,palmButton; MemoStore store;
 final Handler handler=new Handler(Looper.getMainLooper()); NativeInk nativeInk; boolean minimized,attached,erase,palmLocked,fastWanted=true,screenOff,resizing; ResizePreview resizePreview; long saveRevision; int w,h,shade=110;

 final Runnable startNative=()->{if(attached&&!minimized&&!erase&&!screenOff&&!resizing&&fastWanted&&ink!=null&&ink.bitmap!=null&&!store.legacyNormalized)nativeInk.start(ink);};
 final BroadcastReceiver screen=new BroadcastReceiver(){public void onReceive(Context c,Intent i){screenOff=Intent.ACTION_SCREEN_OFF.equals(i.getAction());if(screenOff){endResizePreview();pauseInk();if(palmLocked)setPalmLock(false,false);}else schedule();}};
 int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
 int sw(){return getResources().getDisplayMetrics().widthPixels;} int sh(){return getResources().getDisplayMetrics().heightPixels;}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onCreate(){super.onCreate();wm=(WindowManager)getSystemService(WINDOW_SERVICE);store=new MemoStore(this);nativeInk=new NativeInk(this);IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_SCREEN_ON);registerReceiver(screen,filter);}
 @Override public int onStartCommand(Intent i,int f,int id){
 if(i!=null&&"dev.floatingmemo.CLOSE".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
 NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("memo","Floating Memo",NotificationManager.IMPORTANCE_LOW));
 PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
 PendingIntent dismiss=PendingIntent.getService(this,1,new Intent(this,MemoService.class).setAction("dev.floatingmemo.CLOSE"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
 startForeground(1,new Notification.Builder(this,"memo").setContentTitle("Floating Memo").setContentText("Floating notebook is running").setSmallIcon(android.R.drawable.ic_menu_edit).setContentIntent(open).addAction(android.R.drawable.ic_menu_close_clear_cancel,"Close memo",dismiss).build());
 if(!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}if(!attached){try{show();}catch(RuntimeException e){android.util.Log.e("FloatingMemo","Overlay failed",e);stopSelf();}}else schedule();return START_NOT_STICKY;}
 TextView text(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(Color.BLACK);t.setGravity(Gravity.CENTER);return t;}
 TextView button(LinearLayout r,String s,Runnable action){TextView t=text(s,14);t.setBackgroundColor(0xffeeeeee);r.addView(t,new LinearLayout.LayoutParams(0,dp(39),1));t.setOnClickListener(v->action.run());return t;}
 void show(){SharedPreferences prefs=getSharedPreferences("window",0);w=prefs.getInt("w",(int)(sw()*.72));h=prefs.getInt("h",(int)(sh()*.42));shade=prefs.getInt("shade",110);fastWanted=prefs.getBoolean("fast_v04",true);
 p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,PixelFormat.TRANSLUCENT);p.gravity=Gravity.TOP|Gravity.LEFT;p.x=prefs.getInt("x",dp(10));p.y=prefs.getInt("y",dp(55));clamp();
 root=new FrameLayout(this){
  @Override public boolean dispatchTouchEvent(MotionEvent e){
   if(e.getActionMasked()==MotionEvent.ACTION_OUTSIDE){return false;}
   boolean handled=super.dispatchTouchEvent(e);
   return handled||palmLocked;
  }
  @Override public boolean onTouchEvent(MotionEvent e){return palmLocked||super.onTouchEvent(e);}
 };root.setBackgroundColor(Color.TRANSPARENT);root.setMotionEventSplittingEnabled(true);
 panel=new LinearLayout(this);panel.setOrientation(1);panel.setPadding(dp(1),dp(1),dp(1),dp(1));android.graphics.drawable.GradientDrawable border=new android.graphics.drawable.GradientDrawable();border.setColor(Color.TRANSPARENT);border.setStroke(dp(1),Color.DKGRAY);panel.setBackground(border);
 LinearLayout head=new LinearLayout(this);head.setBackgroundColor(0xffdddddd);panel.addView(head,new LinearLayout.LayoutParams(-1,dp(42)));
 title=text("Memo",15);head.addView(title,new LinearLayout.LayoutParams(0,-1,1));title.setOnTouchListener(new Drag(false));
 TextView min=text("− / +",16);head.addView(min,new LinearLayout.LayoutParams(dp(60),-1));min.setOnClickListener(v->toggle());
 TextView close=text("×",20);head.addView(close,new LinearLayout.LayoutParams(dp(38),-1));close.setOnClickListener(v->stopSelf());
 toolbar=new LinearLayout(this);toolbar.setBackgroundColor(Color.WHITE);panel.addView(toolbar,new LinearLayout.LayoutParams(-1,dp(40)));
 button(toolbar,"‹",()->change(-1));button(toolbar,"›",()->change(1));button(toolbar,"New",()->{pauseInk();store.notes.add(new MemoStore.Note());store.index=store.notes.size()-1;refresh();});
 button(toolbar,"Undo",()->{pauseInk();ArrayList<MemoStore.Stroke> a=store.current().strokes;if(!a.isEmpty())a.remove(a.size()-1);refresh();});
 TextView er=button(toolbar,"Erase",()->{});er.setOnClickListener(v->{pauseInk();erase=!erase;er.setText(erase?"Pen":"Erase");refresh();});
 palmButton=button(toolbar,"Palm off",()->setPalmLock(!palmLocked,true));palmButton.setTextSize(12);palmButton.setContentDescription("Palm Lock off");
 button(toolbar,"Shade",()->{pauseInk();shade=shade==0?75:shade==75?145:shade==145?215:shade==215?255:0;ink.invalidate();persist();schedule();});
 ink=new Ink();panel.addView(ink,new LinearLayout.LayoutParams(-1,0,1));
 footer=new LinearLayout(this);footer.setBackgroundColor(0xffeeeeee);panel.addView(footer,new LinearLayout.LayoutParams(-1,dp(32)));
 status=text("",12);footer.addView(status,new LinearLayout.LayoutParams(0,-1,1));
 mode=text(fastWanted?"Fast: starting":"Fast: off",12);footer.addView(mode,new LinearLayout.LayoutParams(dp(120),-1));mode.setOnClickListener(v->{pauseInk();fastWanted=!fastWanted;mode.setText(fastWanted?"Fast: starting":"Fast: off");persist();schedule();});
 TextView resize=text("↘",18);footer.addView(resize,new LinearLayout.LayoutParams(dp(42),-1));resize.setOnTouchListener(new Drag(true));
 root.addView(panel,new FrameLayout.LayoutParams(p.width,p.height,Gravity.TOP|Gravity.LEFT));
 wm.addView(root,windowParams());attached=true;save();schedule();}
 void save(){
  if(title!=null)title.setText("Memo "+(store.index+1)+"/"+store.notes.size());
  if(store.legacyNormalized)return;
  if(status!=null)status.setText("Saving…");
  final long revision=++saveRevision;
  store.saveAsync(ok->handler.post(()->{if(status!=null&&revision==saveRevision)status.setText(ok?"Saved":"SAVE FAILED");}));
 }
 void pauseInk(){handler.removeCallbacks(startNative);if(nativeInk!=null)nativeInk.stop();if(ink!=null){ink.finish();ink.invalidate();}}
 void schedule(){handler.removeCallbacks(startNative);if(attached&&!minimized&&!erase&&!screenOff&&!resizing&&fastWanted)handler.postDelayed(startNative,300);else if(mode!=null)mode.setText(fastWanted?"Fast: paused":"Fast: off");}
 void nativeStroke(MemoStore.Note note,MemoStore.Stroke stroke){if(stroke.points.isEmpty()||store==null)return;if(attached&&store.current()==note&&ink!=null)ink.accept(stroke);else{note.strokes.add(stroke);save();}}
 void refresh(){ink.rebuild();save();schedule();}
 void change(int d){pauseInk();store.index=Math.max(0,Math.min(store.notes.size()-1,store.index+d));refresh();}
 void toggle(){endResizePreview();pauseInk();save();minimized=!minimized;if(minimized){palmLocked=false;updatePalmButton();}if(minimized){w=p.width;h=p.height;p.width=dp(220);p.height=dp(44);}else{p.width=w;p.height=h;}int vis=minimized?View.GONE:View.VISIBLE;toolbar.setVisibility(vis);ink.setVisibility(vis);footer.setVisibility(vis);update();persist();schedule();}
 void clamp(){p.width=Math.min(sw(),Math.max(dp(100),p.width));p.height=Math.min(sh()-dp(20),Math.max(dp(44),p.height));p.x=Math.max(0,Math.min(p.x,sw()-p.width));p.y=Math.max(0,Math.min(p.y,sh()-p.height-dp(20)));}
 // p always holds the memo's own geometry. Only the host window expands when locked.
 WindowManager.LayoutParams windowParams(){
  WindowManager.LayoutParams actual=new WindowManager.LayoutParams();
  actual.copyFrom(p);
  if(palmLocked&&!minimized){actual.width=WindowManager.LayoutParams.MATCH_PARENT;actual.height=WindowManager.LayoutParams.MATCH_PARENT;actual.x=0;actual.y=0;actual.flags&=~WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;}
  return actual;
 }
 void updatePalmButton(){if(palmButton!=null){palmButton.setText(palmLocked?"Palm ON":"Palm off");palmButton.setContentDescription(palmLocked?"Palm Lock on; tap to unlock":"Palm Lock off; tap to lock");palmButton.setBackgroundColor(palmLocked?Color.BLACK:0xffeeeeee);palmButton.setTextColor(palmLocked?Color.WHITE:Color.BLACK);}}
 void setPalmLock(boolean enabled,boolean restartInk){
  if(!attached||minimized||palmLocked==enabled)return;
  endResizePreview();pauseInk();palmLocked=enabled;updatePalmButton();
  try{update();}catch(RuntimeException e){android.util.Log.e("FloatingMemo","Palm Lock window update failed",e);palmLocked=false;updatePalmButton();try{update();}catch(RuntimeException unrecoverable){stopSelf();return;}Toast.makeText(this,"Palm Lock unavailable",Toast.LENGTH_LONG).show();}
  if(restartInk)schedule();
 }
 void update(){
  clamp();if(!attached)return;
  FrameLayout.LayoutParams child=new FrameLayout.LayoutParams(p.width,p.height,Gravity.TOP|Gravity.LEFT);
  if(palmLocked&&!minimized){child.leftMargin=p.x;child.topMargin=p.y;}
  panel.setLayoutParams(child);
  wm.updateViewLayout(root,windowParams());
 }
 void persist(){if(p!=null)getSharedPreferences("window",0).edit().putInt("x",p.x).putInt("y",p.y).putInt("w",w).putInt("h",h).putInt("shade",shade).putBoolean("fast_v04",fastWanted).apply();}
 @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(attached){endResizePreview();pauseInk();update();schedule();}}
 @Override public void onDestroy(){endResizePreview();pauseInk();if(store!=null)save();persist();if(attached){wm.removeView(root);attached=false;palmLocked=false;}unregisterReceiver(screen);if(store!=null)handler.postDelayed(store::close,5000);super.onDestroy();}
 // A fixed-size, touch-transparent preview surface: no window layout changes,
 // bitmap allocation, note replay or native initialization during the gesture.
 class ResizePreview extends View {
  final Paint pen=new Paint();final int[] loc=new int[2];int x,y,width,height;
  ResizePreview(int x,int y,int w,int h){super(MemoService.this);this.x=x;this.y=y;width=w;height=h;pen.setColor(Color.BLACK);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(2));setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
  void target(int w,int h){if(width==w&&height==h)return;width=w;height=h;postInvalidateOnAnimation();}
  @Override protected void onDraw(Canvas c){super.onDraw(c);getLocationOnScreen(loc);float l=x-loc[0],t=y-loc[1],r=l+width,b=t+height;float inset=dp(1);c.drawRect(l+inset,t+inset,r-inset,b-inset,pen);float grip=dp(18);c.drawLine(r-grip,b-inset,r-inset,b-grip,pen);}
 }
 void beginResizePreview(){
  endResizePreview();resizing=true;int[] loc=new int[2];panel.getLocationOnScreen(loc);
  ResizePreview v=new ResizePreview(loc[0],loc[1],p.width,p.height);
  WindowManager.LayoutParams lp=new WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
  lp.gravity=Gravity.TOP|Gravity.LEFT;lp.alpha=.72f;
  try{wm.addView(v,lp);resizePreview=v;}catch(RuntimeException e){android.util.Log.w("FloatingMemo","Resize outline unavailable",e);}
 }
 void endResizePreview(){resizing=false;if(resizePreview!=null){try{wm.removeViewImmediate(resizePreview);}catch(RuntimeException e){android.util.Log.w("FloatingMemo","Resize outline removal",e);}resizePreview=null;}}
 class Drag implements View.OnTouchListener{
  final boolean resize;float x,y;int px,py,ow,oh,tw,th;Drag(boolean r){resize=r;}
  void target(MotionEvent e){
   int dx=Math.round(e.getRawX()-x),dy=Math.round(e.getRawY()-y);
   int maxW=Math.max(1,sw()-px),maxH=Math.max(1,sh()-dp(20)-py);
   tw=Math.min(maxW,Math.max(Math.min(dp(300),maxW),ow+dx));
   th=Math.min(maxH,Math.max(Math.min(dp(220),maxH),oh+dy));
  }
  public boolean onTouch(View v,MotionEvent e){switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:
    pauseInk();x=e.getRawX();y=e.getRawY();px=p.x;py=p.y;ow=p.width;oh=p.height;tw=ow;th=oh;if(resize)beginResizePreview();return true;
   case MotionEvent.ACTION_MOVE:
    if(resize){if(resizing){target(e);if(resizePreview!=null)resizePreview.target(tw,th);}}
    else{p.x=px+Math.round(e.getRawX()-x);p.y=py+Math.round(e.getRawY()-y);update();}return true;
   case MotionEvent.ACTION_UP:
    if(resize){if(!resizing)return true;target(e);endResizePreview();if(tw!=ow||th!=oh){p.width=tw;p.height=th;update();}}
    if(!minimized){w=p.width;h=p.height;}persist();schedule();return true;
   case MotionEvent.ACTION_CANCEL:
    if(resize)endResizePreview();if(!minimized){w=p.width;h=p.height;}persist();schedule();return true;
   default:return true;
  }}
 }
 class Ink extends View{
 Bitmap bitmap; Canvas cache; final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG); MemoStore.Stroke stroke; int pointer=-1;
 Ink(){super(MemoService.this);paint.setColor(Color.BLACK);paint.setStrokeCap(Paint.Cap.ROUND);}
 @Override protected void onSizeChanged(int a,int b,int oa,int ob){
  if(a<=0||b<=0)return;
  pauseInk();boolean migrated=store.migrateLegacy(a,b);
  // Keep a screen-sized fixed-coordinate raster, independent of the visible
  // viewport. Resizing usually only changes Android's clip rectangle.
  if(bitmap==null||bitmap.getWidth()<a||bitmap.getHeight()<b){
   bitmap=Bitmap.createBitmap(Math.max(a,sw()),Math.max(b,sh()),Bitmap.Config.ARGB_8888);
   cache=new Canvas(bitmap);rebuild();
  }else if(migrated)rebuild();else invalidate();
  if(migrated)save();schedule();
 }
 Bitmap viewportSnapshot(){
  int a=getWidth(),b=getHeight();if(a<=0||b<=0||bitmap==null)return null;
  Bitmap visible=Bitmap.createBitmap(a,b,Bitmap.Config.ARGB_8888);
  new Canvas(visible).drawBitmap(bitmap,0f,0f,null);return visible;
 }
 float width(float v){return dp(1)+dp(3)*(float)(Math.log1p(3*Math.max(0,Math.min(1,v)))/Math.log(4));}
 void segment(Canvas c,Paint pp,MemoStore.Point a,MemoStore.Point b){float x=a.x,y=a.y,xx=b.x,yy=b.y;pp.setStrokeWidth(width(b.p));if(x==xx&&y==yy)c.drawCircle(x,y,pp.getStrokeWidth()/2,pp);else c.drawLine(x,y,xx,yy,pp);}
 void rebuild(){if(cache==null)return;bitmap.eraseColor(Color.TRANSPARENT);for(MemoStore.Stroke s:store.current().strokes){MemoStore.Point prev=null;for(MemoStore.Point q:s.points){segment(cache,paint,prev==null?q:prev,q);prev=q;}}invalidate();}
 @Override protected void onDraw(Canvas c){c.drawColor(Color.argb(shade,255,255,255));if(bitmap!=null)c.drawBitmap(bitmap,0,0,null);}
 void append(float x,float y,float pressure){if(stroke==null||cache==null)return;MemoStore.Point b=new MemoStore.Point(Math.max(0,Math.min(getWidth(),x)),Math.max(0,Math.min(getHeight(),y)),pressure);MemoStore.Point a=stroke.points.isEmpty()?b:stroke.points.get(stroke.points.size()-1);stroke.points.add(b);segment(cache,paint,a,b);invalidate();}
 void eraseAt(float x,float y){ArrayList<MemoStore.Stroke> a=store.current().strokes;for(int i=a.size()-1;i>=0;i--){for(MemoStore.Point q:a.get(i).points){if(Math.hypot(x-q.x,y-q.y)<dp(14)){a.remove(i);rebuild();save();return;}}}}
 void finish(){if(stroke!=null){MemoStore.Stroke done=stroke;stroke=null;if(!done.points.isEmpty()){store.current().strokes.add(done);save();}}pointer=-1;}
 void accept(MemoStore.Stroke s){if(!s.points.isEmpty()){store.current().strokes.add(s);MemoStore.Point prev=null;for(MemoStore.Point q:s.points){if(cache!=null)segment(cache,paint,prev==null?q:prev,q);prev=q;}invalidate();save();}}
 @Override public boolean onTouchEvent(MotionEvent e){if(resizing||(nativeInk!=null&&nativeInk.active))return true;int a=e.getActionMasked(),j=e.getActionIndex();if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_POINTER_DOWN){if(pointer!=-1||!(e.getToolType(j)==MotionEvent.TOOL_TYPE_STYLUS||e.getToolType(j)==MotionEvent.TOOL_TYPE_ERASER))return true;handler.removeCallbacks(startNative);pointer=e.getPointerId(j);if(erase||e.getToolType(j)==MotionEvent.TOOL_TYPE_ERASER){eraseAt(e.getX(j),e.getY(j));return true;}stroke=new MemoStore.Stroke();append(e.getX(j),e.getY(j),e.getPressure(j));return true;}if(a==MotionEvent.ACTION_CANCEL){finish();return true;}int k=e.findPointerIndex(pointer);if(k<0){if(pointer!=-1)finish();return true;}if(a==MotionEvent.ACTION_MOVE){if(stroke!=null){for(int i=0;i<e.getHistorySize();i++)append(e.getHistoricalX(k,i),e.getHistoricalY(k,i),e.getHistoricalPressure(k,i));append(e.getX(k),e.getY(k),e.getPressure(k));}else eraseAt(e.getX(k),e.getY(k));}else if((a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_POINTER_UP)&&e.getPointerId(j)==pointer){if(stroke!=null)append(e.getX(k),e.getY(k),e.getPressure(k));finish();schedule();}return true;}
 }
}
