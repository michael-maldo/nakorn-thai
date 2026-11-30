package dev.techlabs.staffplatform.features.smtpsettings;
import com.google.gson.*;
import java.util.*;
/** Synthetic configuration; cannot open a connection or deliver email. */
public final class SmtpFixtures{
  public static Map<String,String> fields(){
    Map<String,String> values=new LinkedHashMap<>();values.put("host","smtp.example.test");values.put("port","587");
    values.put("username","fixture-user");values.put("from","sender@example.test");values.put("starttls","true");return values;
  }
  public static JsonObject response(){
    JsonObject json=new JsonObject(),row=new JsonObject(),fields=new JsonObject(),sources=new JsonObject(),flags=new JsonObject();
    fields().forEach(fields::addProperty);for(String key:SmtpSettingsApi.KEYS)sources.addProperty(key,"ENVIRONMENT_DEFAULT");
    sources.addProperty("password","DASHBOARD");flags.addProperty("password",true);row.add("fields",fields);row.add("sources",sources);
    row.add("secretsConfigured",flags);row.addProperty("version",7);row.addProperty("configured",true);row.addProperty("enabled",false);
    row.addProperty("state","CONFIGURED");row.addProperty("validationStatus","NOT_TESTED");json.add("SMTP",row);json.addProperty("encryptionAvailable",true);return json;
  }
  public static SmtpSettingsApi.Snapshot snapshot(){
    try{return SmtpSettingsApi.decode(response());}catch(Exception e){throw new AssertionError(e);}
  }
}
