package dev.techlabs.staffplatform.features.restaurantmenu;
import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.View;

/** Same cover/focus and layer transform as React MenuPhoto; the outer 1.45 frame clips. */
public final class MenuPhotoView extends View {
  private Bitmap bitmap;private float x=50,y=50,zoom=1,rotation;
  private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  private final RectF destination=new RectF();
  public MenuPhotoView(Context context){super(context);}
  public MenuPhotoView(Context context,AttributeSet attrs){super(context,attrs);}
  public void photo(Bitmap bitmap){this.bitmap=bitmap;invalidate();}
  public void focus(float x,float y,float zoom,float rotation){this.x=x;this.y=y;this.zoom=zoom;this.rotation=rotation;invalidate();}
  @Override protected void onMeasure(int widthSpec,int heightSpec){
    int width=MeasureSpec.getSize(widthSpec);setMeasuredDimension(width,Math.round(width/1.45f));
  }
  @Override protected void onDraw(Canvas canvas){
    super.onDraw(canvas);canvas.drawColor(Color.LTGRAY);if(bitmap==null)return;
    float width=getWidth(),height=getHeight(),scale=Math.max(width/bitmap.getWidth(),height/bitmap.getHeight());
    float photoWidth=bitmap.getWidth()*scale,photoHeight=bitmap.getHeight()*scale;
    float left=(width-photoWidth)*x/100,top=(height-photoHeight)*y/100;
    canvas.save();canvas.clipRect(0,0,width,height);
    canvas.scale(zoom,zoom,width*x/100,height*y/100);
    canvas.rotate(rotation,width*x/100,height*y/100);
    destination.set(left,top,left+photoWidth,top+photoHeight);canvas.drawBitmap(bitmap,null,destination,paint);
    canvas.restore();
  }
}
