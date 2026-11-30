package dev.techlabs.staffplatform.features.restaurantmenu;

import android.content.ContentResolver;
import android.graphics.*;
import android.net.Uri;
import java.io.*;

/** Bounded worker-thread reads from the system document picker; no broad storage permission. */
public final class MenuImageFiles {
  public static final int MAX_BYTES=8*1024*1024;
  public static final class Upload {
    public final byte[] bytes;public final String mime;
    public Upload(byte[] bytes,String mime){this.bytes=bytes;this.mime=mime;}
  }
  public static Upload read(ContentResolver resolver,Uri uri)throws IOException{
    byte[] bytes;
    try(InputStream input=resolver.openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
      if(input==null)throw new IOException("Selected image is unavailable.");
      byte[] buffer=new byte[8192];int count;
      while((count=input.read(buffer))!=-1){
        if(out.size()+count>MAX_BYTES)throw new IOException("Choose JPEG or PNG up to 8 MB.");out.write(buffer,0,count);
      }bytes=out.toByteArray();
    }
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
    BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
    if(bounds.outWidth<=0||bounds.outHeight<=0||(long)bounds.outWidth*bounds.outHeight>16000000
        ||!("image/jpeg".equals(bounds.outMimeType)||"image/png".equals(bounds.outMimeType)))
      throw new IOException("Choose a valid JPEG or PNG up to 16 megapixels.");
    return new Upload(bytes,bounds.outMimeType);
  }
  public static Bitmap preview(byte[] bytes)throws IOException{
    BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
    BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
    if(options.outWidth<=0||options.outHeight<=0||(long)options.outWidth*options.outHeight>16000000)throw new IOException("Invalid image.");
    options.inSampleSize=1;while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>1024)options.inSampleSize*=2;
    options.inJustDecodeBounds=false;Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
    if(bitmap==null)throw new IOException("Image preview unavailable.");return bitmap;
  }
  private MenuImageFiles(){}
}
