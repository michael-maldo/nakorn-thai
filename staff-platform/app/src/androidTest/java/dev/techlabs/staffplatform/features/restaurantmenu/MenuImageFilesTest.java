package dev.techlabs.staffplatform.features.restaurantmenu;
import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class MenuImageFilesTest {
  private Context context;private File file;
  @Before public void setup(){context=InstrumentationRegistry.getInstrumentation().getTargetContext();file=new File(context.getCacheDir(),"menu-invalid-fixture");}
  @After public void cleanup(){if(file.exists())assertTrue(file.delete());}
  @Test public void invalidImageNeverReachesUpload()throws Exception{
    try(FileOutputStream out=new FileOutputStream(file)){out.write(new byte[]{1,2,3,4});}
    assertThrows(IOException.class,()->MenuImageFiles.read(context.getContentResolver(),Uri.fromFile(file)));
  }
  @Test public void largerThanEightMiBIsRejectedBeforeDecode()throws Exception{
    try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.setLength(8*1024*1024+1);}
    assertThrows(IOException.class,()->MenuImageFiles.read(context.getContentResolver(),Uri.fromFile(file)));
  }
  @Test public void largerThanSixteenMegapixelsIsRejectedUsingBounds()throws Exception{
    Bitmap bitmap=Bitmap.createBitmap(4096,4096,Bitmap.Config.RGB_565);
    try(FileOutputStream out=new FileOutputStream(file)){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
    assertTrue(file.length()<8*1024*1024);
    assertThrows(IOException.class,()->MenuImageFiles.read(context.getContentResolver(),Uri.fromFile(file)));
  }
}
