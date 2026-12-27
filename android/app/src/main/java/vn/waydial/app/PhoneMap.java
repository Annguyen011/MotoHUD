package vn.waydial.app;

import android.graphics.*;
import android.os.SystemClock;
import android.util.LruCache;
import java.util.*;
import java.util.concurrent.*;

/** North-up phone viewport. Only the single worker accesses the vector source. */
final class PhoneMap {
    private static final int SIDE=896, N=1<<MapPatch.ZOOM;
    private static final class Tile {
        final Bitmap image;
        final List<MapTile.Label> labels;
        Tile(Bitmap b,List<MapTile.Label> l){image=b;labels=l;}
    }
    private final LruCache<Integer,Tile> cache=new LruCache<>(10);
    private final LruCache<Integer,Long> retry=new LruCache<>(32);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final MapSource source;
    private final MapPreview view;
    private final float dp;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Map<RectF,DriveApi.Destination> hits=new LinkedHashMap<>();
    private final Set<String> names=new HashSet<>();
    private double left,top,span;
    private boolean busy;
    PhoneMap(MapPreview v){
        view=v;dp=v.getResources().getDisplayMetrics().density;
        source=new MapSource(v.getContext().getApplicationContext(),ignored->{},"phone14");
    }
    void close(){worker.shutdownNow();source.close();cache.evictAll();}
    void clear(){hits.clear();span=0;}
    private void load(int x,int y,double unit){
        int key=y*N+x;
        Long wait=retry.get(key);
        if(busy || worker.isShutdown() || (wait!=null && wait>SystemClock.elapsedRealtime()))return;
        busy=true;
        worker.execute(()->{
            try{
                MapTile data=source.tile(x,y);
                Bitmap b=Bitmap.createBitmap(SIDE,SIDE,Bitmap.Config.RGB_565);
                Canvas c=new Canvas(b);c.drawColor(MapPreview.PALETTE[0]);
                Matrix matrix=new Matrix();matrix.setScale(SIDE,SIDE);
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
                for(int kind:MapTile.ORDER){
                    p.setColor(MapPreview.PALETTE[kind]);
                    data.draw(c,p,matrix,(float)(SIDE/unit),kind);
                }
                Tile tile=new Tile(b,data.labels);
                view.post(()->{if(!worker.isShutdown())cache.put(key,tile);busy=false;view.invalidate();});
            }catch(Exception error){
                view.post(()->{busy=false;retry.put(key,SystemClock.elapsedRealtime()+20000);
                    view.invalidate();view.postInvalidateDelayed(20100);});
            }
        });
    }
    NavEngine.Point point(float x,float y){
        if(span<=0)return null;
        double tx=left+x/span,ty=top+y/span;
        if(tx<0||ty<0||tx>=N||ty>=N)return null;
        return new NavEngine.Point(Math.toDegrees(Math.atan(Math.sinh(Math.PI*(1-2*ty/N)))),tx/N*360-180);
    }
    float[] project(NavEngine.Point p){
        return new float[]{(float)((MapPatch.tileX(p.lon)-left)*span),(float)((MapPatch.tileY(p.lat)-top)*span)};
    }
    DriveApi.Destination hit(float x,float y){
        for(Map.Entry<RectF,DriveApi.Destination> entry:hits.entrySet())
            if(entry.getKey().contains(x,y))return entry.getValue();
        return null;
    }
    void draw(Canvas c,NavEngine.Point center,float ax,float ay,float scale){
        double unit=MapPatch.pixelsPerTile(center.lat);
        int w=view.getWidth(),h=view.getHeight();
        span=unit*scale;
        left=MapPatch.tileX(center.lon)-ax/span;top=MapPatch.tileY(center.lat)-ay/span;
        hits.clear();names.clear();
        int x0=Math.max(0,(int)Math.floor(left)),x1=Math.min(N-1,(int)(left+w/span));
        int y0=Math.max(0,(int)Math.floor(top)),y1=Math.min(N-1,(int)(top+h/span));
        int mx=(int)(left+w/(2*span)),my=(int)(top+h/(2*span));
        if(mx>=0&&my>=0&&mx<N&&my<N&&cache.get(my*N+mx)==null)load(mx,my,unit);
        boolean visible=false;
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++){
            Tile t=cache.get(y*N+x);
            if(t==null){load(x,y,unit);continue;}
            float l=(float)((x-left)*span),u=(float)((y-top)*span);
            c.drawBitmap(t.image,null,new RectF(l,u,l+(float)span+.5f,u+(float)span+.5f),paint);
            visible=true;
        }
        // One optional tile on the actual route. Leave room for every visible
        // tile in the LRU even when zoomed out, and never guess a bearing.
        NavEngine.Point ahead=view.upcoming;
        if(visible && !busy && ahead!=null && (x1-x0+1)*(y1-y0+1)<10){
            int x=(int)MapPatch.tileX(ahead.lon),y=(int)MapPatch.tileY(ahead.lat);
            if(x>=0 && x<N && y>=0 && y<N && cache.get(y*N+x)==null)
                load(x,y,MapPatch.pixelsPerTile(ahead.lat));
        }
        if(!visible){
            paint.setTextSize(12*dp);paint.setColor(0xff48615a);
            c.drawText(busy?"Đang tải bản đồ…":"Chưa tải được nền · Kiểm tra mạng",12*dp,22*dp,paint);
        }
        for(int i=0;i<Campus.LAT.length;i++){
            DriveApi.Destination campus=new DriveApi.Destination(Campus.LAT[i],Campus.LON[i],Campus.LABEL[i]+" · Tâm khuôn viên");
            float[] pos=project(campus);
            label(c,pos[0],pos[1],Campus.LABEL[i],0,campus);
        }
        for(int rank=1;rank<=3;rank++)for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++){
            Tile t=cache.get(y*N+x);
            if(t==null)continue;
            for(MapTile.Label l:t.labels){
                if(hits.size()>=36)return;
                if(l.rank==rank)label(c,(float)((x+(double)l.x-left)*span),(float)((y+(double)l.y-top)*span),l.title,rank,null);
            }
        }
    }
    private void label(Canvas c,float x,float y,String name,int rank,DriveApi.Destination target){
        int w=view.getWidth(),h=view.getHeight();
        if(x<0||x>w||y<0||y>h-18*dp||names.contains(name))return;
        paint.setTextSize(dp*(rank==0?13:rank==2?10:11));
        paint.setFakeBoldText(rank<=1);
        String title=android.text.TextUtils.ellipsize(name,new android.text.TextPaint(paint),
                Math.min(w-16*dp,170*dp),android.text.TextUtils.TruncateAt.END).toString();
        float tw=paint.measureText(title),tx=Math.max(6*dp,Math.min(w-tw-6*dp,x-tw/2)),ty=y+16*dp;
        if(ty>h-20*dp)ty=y-8*dp;
        RectF bounds=new RectF(tx-5*dp,Math.min(y-6*dp,ty-14*dp),tx+tw+5*dp,Math.max(ty+6*dp,y+6*dp));
        for(RectF r:hits.keySet())if(RectF.intersects(r,bounds))return;
        if(rank!=2 && target==null){
            NavEngine.Point p=point(x,y);if(p==null)return;
            target=new DriveApi.Destination(p.lat,p.lon,name);
        }
        hits.put(bounds,target);names.add(name);
        paint.setStrokeJoin(Paint.Join.ROUND);paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);paint.setStrokeWidth(dp*3);c.drawText(title,tx,ty,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(rank<=1?0xff244caa:rank==2?0xff586268:0xff00685e);
        c.drawText(title,tx,ty,paint);
        if(rank!=2)c.drawCircle(x,y,dp*(rank==0?5:3),paint);
    }
}
