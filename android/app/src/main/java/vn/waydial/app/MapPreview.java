package vn.waydial.app;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import java.io.IOException;

/** Independent phone map with a separate synthetic demo surface. */
final class MapPreview extends View {
    static final int[] PALETTE = {
        0xffedf2ef,0xffcce7d5,0xffaddbe4,0xffd8ddd8,0xfffcfcfa,0xffffffff,
        0xfff8fbfa,0xfff7dc9f,0xffbbc6c2,0xffbec9c4,0xffe4eae6,0xffe4eae6,
        0xffedf2ef,0xffedf2ef,0xffedf2ef,0xffedf2ef
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaleDetector;
    private final PhoneMap phone;
    private MapPatch patch,requested;
    private Bitmap bitmap;
    private final java.util.concurrent.ExecutorService decoder=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile int generation;
    void release(){
        generation++;
        phone.close();decoder.shutdownNow();
        bitmap=null;
    }
    private NavEngine.Frame frame;
    private short[] route;
    private boolean demo;
    private boolean following;
    private double yawBias,dxBias,dyBias;
    private long movedAt;
    private int blendMs=1;
    private double remaining(long now){
        double t=Math.max(0,Math.min(1,(now-movedAt)/(double)blendMs));
        return (1-t)*(1-t)*(1+2*t);
    }
    int routeColor=0xff2169ea;
    DriveApi.Destination destination;
    NavEngine.Point upcoming;
    boolean inspecting;
    java.util.function.Consumer<DriveApi.Destination> onPin;
    private final android.view.GestureDetector gestures;
    private float originX,originY,drawScale;
    private float zoom=1, shiftX, shiftY, downX, downY;
    MapPreview(Context c) {
        super(c);phone=new PhoneMap(this);
        setContentDescription("Bản đồ MotoHUD, chụm hai ngón để thu phóng");
        gestures=new android.view.GestureDetector(c,new android.view.GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapUp(MotionEvent e){
                if(following || onPin==null)return false;
                DriveApi.Destination target=phone.hit(e.getX(),e.getY());
                if(target!=null)onPin.accept(target);
                return target!=null;
            }
            @Override public void onLongPress(MotionEvent e){
                if(following || onPin==null || scaleDetector.isInProgress())return;
                NavEngine.Point p=phone.point(e.getX(),e.getY());
                if(p==null)return;
                onPin.accept(new DriveApi.Destination(p.lat,p.lon,
                    String.format(java.util.Locale.US,"Ghim · %.5f, %.5f",p.lat,p.lon)));
            }
        });
        scaleDetector = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoomBy(d.getScaleFactor()); return true;
            }
        });
    }
    void show(MapPatch input, NavEngine.Frame place, short[] path, boolean demo) {
        following=demo || (!inspecting && input!=null && place!=null && path!=null && input.pose(place)!=null);
        final MapPatch next=following?input:null;
        if(place!=frame){
            long now=android.os.SystemClock.elapsedRealtime();
            double k=remaining(now);
            if(following && frame!=null && place!=null && this.demo==demo && now-movedAt<2100 &&
                    NavEngine.distance(frame.origin,place.origin)<50){
                yawBias=NavEngine.shortArc(frame.heading+k*yawBias-place.heading);
                double unit=MapPatch.pixelsPerTile(place.origin.lat);
                dxBias=(MapPatch.tileX(frame.origin.lon)-MapPatch.tileX(place.origin.lon))*unit+k*dxBias;
                dyBias=(MapPatch.tileY(frame.origin.lat)-MapPatch.tileY(place.origin.lat))*unit+k*dyBias;
                blendMs=demo?180:(int)Math.max(180,Math.min(720,(now-movedAt)*.75));
            }else yawBias=dxBias=dyBias=0;
            movedAt=now;
        }
        this.demo=demo; this.frame=place; this.route=path;
        if (next!=requested) {
            requested=next;
            int request=++generation;
            boolean continuous=next!=null && patch!=null && bitmap!=null && !demo && !inspecting
                && frame!=null && NavEngine.distance(next.center,patch.center)<MapPatch.SIZE/2;
            if(!continuous){bitmap=null;patch=null;drawScale=0;recenter();}
            if(following)shiftX=shiftY=0;
            if(next!=null && !decoder.isShutdown())decoder.execute(()->{
                if(request!=generation)return;
                try{
                    Bitmap decoded=next.preview(PALETTE);
                    ui.post(()->{
                        if(request!=generation){decoded.recycle();return;}
                        patch=next;bitmap=decoded;drawScale=0;
                        postInvalidateOnAnimation();
                    });
                }catch(IOException ignored){
                    ui.post(()->{
                        if(request==generation){bitmap=null;patch=null;drawScale=0;invalidate();}
                    });
                }
            });
        }
        invalidate();
    }
    void recenter(){ zoom=1; shiftX=shiftY=0; invalidate(); }
    void zoomBy(float f){ float old=zoom;zoom=Math.max(demo?.8f:.4f,Math.min(demo?3.5f:6f,zoom*f));shiftX*=zoom/old;shiftY*=zoom/old; invalidate(); }
    private float dp(float n){ return n*getResources().getDisplayMetrics().density; }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(PALETTE[0]);
        float w=getWidth(), h=getHeight();
        NavEngine.Point center=inspecting?destination:frame==null?null:frame.origin;
        boolean shared=following && patch!=null && bitmap!=null && frame!=null && patch.pose(frame)!=null;
        boolean live=!shared && !demo && center!=null && Math.abs(center.lat)<85;
        if(!live)phone.clear();
        boolean ground=live || shared;
        if (!ground) {
            paint.setColor(0xffd9e5df); paint.setStrokeWidth(dp(1));
            for(float i=0;i<w;i+=dp(28)) canvas.drawLine(i,0,i,h,paint);
            for(float i=0;i<h;i+=dp(28)) canvas.drawLine(0,i,w,i,paint);
            paint.setColor(0xff48615a);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(dp(14));
            if(inspecting && destination!=null) {
                pin(canvas,w/2,h/2,1);
                canvas.drawText(String.format(java.util.Locale.US,"%.5f, %.5f",destination.lat,destination.lon),w/2,h/2+dp(24),paint);
            } else canvas.drawText("Đang chờ bản đồ GPS",w/2,frame==null?h/2:dp(24),paint);
            if(frame==null)return;
        }
        float scale=live?Math.max(Math.min(w,h)*zoom/800f,(float)(Math.max(w,h)/MapPatch.pixelsPerTile(center.lat)*.56)):
            Math.max(w,h)/(demo?250f:260f)*zoom;
        float[] p=live || frame==null || !ground?new float[]{224,224}:patch.pixel(frame.origin);
        double k=shared?remaining(android.os.SystemClock.elapsedRealtime()):0;
        if(k>0)postInvalidateOnAnimation();
        float riderX=p[0]+(float)(dxBias*k), riderY=p[1]+(float)(dyBias*k);
        float bearing=frame==null?0:(float)Math.toDegrees(frame.heading+yawBias*k);
        float left=w/2-riderX*scale+shiftX, top=h*.62f-riderY*scale+shiftY;
        if (inspecting) {left=w/2-224*scale+shiftX;top=h/2-224*scale+shiftY;}
        if(live)phone.draw(canvas,center,left+224*scale,top+224*scale,scale);
        canvas.save();
        originX=left; originY=top; drawScale=scale;
        if(shared)canvas.rotate(-bearing,left+riderX*scale,top+riderY*scale);
        canvas.translate(left,top); canvas.scale(scale,scale);
        if(shared){
            canvas.drawBitmap(bitmap,0,0,paint);
            if(!demo && destination!=null){
                float[] dest=patch.pixel(destination);
                if(dest[0]>=0 && dest[0]<448 && dest[1]>=0 && dest[1]<448)pin(canvas,dest[0],dest[1],scale);
            }
        }
        if (frame!=null && route!=null && route.length>=4) {
            Path line=new Path();
            double cs=Math.cos(frame.heading), sn=Math.sin(frame.heading);
            for(int i=0;i<route.length;i+=2){
                double right=route[i]/2.0, forward=route[i+1]/2.0;
                float x=p[0]+(float)(right*cs+forward*sn), y=p[1]-(float)(forward*cs-right*sn);
                if(i==0)line.moveTo(x,y);else line.lineTo(x,y);
            }
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xfff8fffc);paint.setStrokeWidth(dp(10)/scale);canvas.drawPath(line,paint);
            paint.setColor(routeColor);paint.setStrokeWidth(dp(6)/scale);canvas.drawPath(line,paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if(live && destination!=null) {
            float[] at=phone.project(destination);
            pin(canvas,(at[0]-left)/scale,(at[1]-top)/scale,scale);
        }
        if (frame!=null) {
            canvas.save();canvas.translate(riderX,riderY);canvas.rotate(bearing);
            float r=dp(14)/scale;paint.setColor(Color.WHITE);canvas.drawCircle(0,0,r,paint);
            paint.setColor(0xff006e78);
            Path arrow=new Path();arrow.moveTo(0,-r*.82f);arrow.lineTo(r*.62f,r*.64f);
            arrow.lineTo(0,r*.32f);arrow.lineTo(-r*.62f,r*.64f);arrow.close();
            canvas.drawPath(arrow,paint);canvas.restore();
        }
        canvas.restore();
    }
    private void pin(Canvas canvas,float x,float y,float scale) {
        float r=dp(12)/scale;
        paint.setColor(0xffd6333e);
        Path tip=new Path();tip.moveTo(x,y);tip.lineTo(x-r*.85f,y-r*1.25f);tip.lineTo(x+r*.85f,y-r*1.25f);tip.close();
        canvas.drawPath(tip,paint);canvas.drawCircle(x,y-r*1.7f,r,paint);
        paint.setColor(Color.WHITE);canvas.drawCircle(x,y-r*1.7f,r*.38f,paint);
        paint.setColor(0xff48615a);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        gestures.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();return true;}
        if(e.getActionMasked()==MotionEvent.ACTION_POINTER_UP){
            int i=e.getActionIndex()==0?1:0;downX=e.getX(i);downY=e.getY(i);
        }
        if(!following && e.getActionMasked()==MotionEvent.ACTION_MOVE && e.getPointerCount()==1 && !scaleDetector.isInProgress()){
            float cap=demo?Math.max(getWidth(),getHeight()):20000*drawScale;
            shiftX=Math.max(-cap,Math.min(cap,shiftX+e.getX()-downX));
            shiftY=Math.max(-cap,Math.min(cap,shiftY+e.getY()-downY));
            downX=e.getX();downY=e.getY();invalidate();
        }
        return true;
    }
}
