package dev.techlabs.staffplatform.shared.network;

import android.util.Log;
import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.util.Arrays;
import okhttp3.ResponseBody;
import retrofit2.*;

/** Diagnostic scope is only the three catalog GETs. No bodies, headers, credentials or raw exception messages. */
public final class MenuReadDiagnostics {
  public static final String TAG="MenuLoad";
  public static boolean handles(String path){
    return Arrays.asList("api/staff/menu/items","api/staff/menu/collections","api/staff/menu/option-groups").contains(path);
  }
  public static final class Failure extends IOException {
    public final String endpoint,location,exceptionClass;
    public final int status;
    Failure(String endpoint,int status,String exceptionClass,String detail,String location){
      super("GET /"+endpoint+": "+detail+(location.isEmpty()?"":" at "+location)+".");
      this.endpoint=endpoint;this.status=status;this.exceptionClass=exceptionClass;this.location=location;
    }
  }
  public static JsonElement read(Call<ResponseBody> call,String path,boolean array)throws IOException{
    Response<ResponseBody> response;
    try{response=call.execute();}
    catch(IOException|RuntimeException error){
      String detail=error instanceof SocketTimeoutException?"Request timed out; check connectivity and refresh"
          :error instanceof UnknownHostException?"Backend host could not be resolved; check connectivity"
          :error instanceof javax.net.ssl.SSLException?"Secure connection failed; check device time and backend certificate"
          :"Backend could not be reached; check connectivity and refresh";
      Failure failure=new Failure(path,0,error.getClass().getSimpleName(),detail,"");
      record(path,0,failure.exceptionClass,detail,"");throw failure;
    }
    int status=response.code();
    if(!response.isSuccessful()){
      if(response.errorBody()!=null)response.errorBody().close();
      String detail="HTTP "+status+(status==401?"; sign in again":status==403?"; ADMIN access denied":status==404?"; check backend deployment/API version":"; refresh or contact the backend administrator");
      record(path,status,ApiFailure.class.getSimpleName(),detail,"");
      // Preserve ApiFailure identity so SessionManager's existing 401/403 revocation logic still runs.
      if(status==401||status==403)throw new ApiFailure(status,"GET /"+path+": "+detail+".");
      throw new Failure(path,status,ApiFailure.class.getSimpleName(),detail,"");
    }
    try(ResponseBody body=response.body()){
      if(body==null)throw new JsonParseException("Missing response body");
      JsonElement result=JsonParser.parseString(body.string());
      if(array?!result.isJsonArray():!result.isJsonObject()){
        String detail="Expected JSON "+(array?"array":"object")+"; check backend API compatibility";
        record(path,status,"JsonParseException",detail,"$");
        throw new Failure(path,status,"JsonParseException",detail,"$");
      }
      record(path,status,"none","Response received","");
      return result;
    }catch(JsonParseException|IllegalStateException error){
      String detail="Malformed JSON; refresh or report a backend response error";
      // Gson messages can contain response values. Never forward them or their stack traces.
      String location=syntaxLocation(error);
      record(path,status,error.getClass().getSimpleName(),detail,location);
      throw new Failure(path,status,error.getClass().getSimpleName(),detail,location);
    }catch(IOException error){
      if(error instanceof Failure)throw error;
      String detail="Response could not be read; check connectivity and refresh";
      record(path,status,error.getClass().getSimpleName(),detail,"");
      throw new Failure(path,status,error.getClass().getSimpleName(),detail,"");
    }
  }
  private static String syntaxLocation(Throwable error){
    String message=error.getMessage();
    if(message!=null){
      java.util.regex.Matcher position=java.util.regex.Pattern.compile("line ([0-9]{1,9}) column ([0-9]{1,9})").matcher(message);
      if(position.find())return "$ (line "+position.group(1)+", column "+position.group(2)+")";
    }
    return "$";
  }
  public static String line(String endpoint,int status,String exception,String detail,String location){
    // Callers supply fixed descriptions and decoder-owned field paths; no server/user strings enter these fields.
    return "method=GET endpoint=/"+endpoint+" status="+(status==0?"unavailable":status)
        +" exception="+exception+" description="+detail+" location="+(location.isEmpty()?"none":location);
  }
  public static void record(String endpoint,int status,String exception,String detail,String location){
    try{Log.i(TAG,line(endpoint,status,exception,detail,location));}
    catch(RuntimeException unavailable){/* Android logging is absent in plain JVM tests. */}
  }
  private MenuReadDiagnostics(){}
}
