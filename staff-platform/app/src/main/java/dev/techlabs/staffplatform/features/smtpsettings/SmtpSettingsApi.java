package dev.techlabs.staffplatform.features.smtpsettings;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;

/** SMTP response mapping never includes the password value. */
public final class SmtpSettingsApi {
  public static final String PATH="api/staff/restaurant/configuration", CSRF="api/staff/restaurant/csrf";
  public static final List<String> KEYS=Collections.unmodifiableList(Arrays.asList("host","port","username","from","starttls"));
  public static final class Snapshot {
    public final long version;
    public final Map<String,String> fields,sources;
    public final boolean configured,enabled,passwordConfigured,encryptionAvailable;
    public final String state,validation,updatedAt,updatedBy,testedAt;
    public Snapshot(long version,Map<String,String> fields,Map<String,String> sources,boolean configured,
        boolean enabled,boolean passwordConfigured,boolean encryptionAvailable,String state,String validation,
        String updatedAt,String updatedBy,String testedAt){
      this.version=version;this.fields=Collections.unmodifiableMap(new LinkedHashMap<>(fields));
      this.sources=Collections.unmodifiableMap(new LinkedHashMap<>(sources));this.configured=configured;
      this.enabled=enabled;this.passwordConfigured=passwordConfigured;this.encryptionAvailable=encryptionAvailable;
      this.state=state;this.validation=validation;this.updatedAt=updatedAt;this.updatedBy=updatedBy;this.testedAt=testedAt;
    }
    @Override public String toString(){return "SmtpConfiguration[redacted]";}
  }
  private static String optional(JsonObject object,String key){
    return object.has(key)&&!object.get(key).isJsonNull()?object.get(key).getAsString():"";
  }
  public static Snapshot decode(JsonObject response)throws IOException{
    try{
      JsonObject row=response.getAsJsonObject("SMTP"),raw=row.getAsJsonObject("fields"),source=row.getAsJsonObject("sources");
      Map<String,String> fields=new LinkedHashMap<>(),sources=new LinkedHashMap<>();
      for(String key:KEYS){fields.put(key,raw.get(key).getAsString());sources.put(key,optional(source,key));}
      sources.put("password",optional(source,"password"));long version=row.get("version").getAsLong();
      if(version<0||!Arrays.asList("true","false").contains(fields.get("starttls")))throw new IllegalArgumentException();
      return new Snapshot(version,fields,sources,row.get("configured").getAsBoolean(),row.get("enabled").getAsBoolean(),
          row.getAsJsonObject("secretsConfigured").get("password").getAsBoolean(),response.get("encryptionAvailable").getAsBoolean(),
          row.get("state").getAsString(),row.get("validationStatus").getAsString(),optional(row,"updatedAt"),
          optional(row,"updatedBy"),optional(row,"testedAt"));
    }catch(RuntimeException invalid){throw new IOException("Incomplete SMTP configuration response.");}
  }
  public static boolean present(char[] value){for(char c:value)if(!Character.isWhitespace(c))return true;return false;}
  public static boolean masked(char[] value){
    if(value.length==0)return false;
    for(char c:value)if(c!='*'&&c!='•'&&c!='●')return false;return true;
  }
  public static JsonObject update(long version,Map<String,String> fields,char[] replacement,boolean clear){
    boolean present=present(replacement);
    if(replacement.length>4096 || present&&(clear||masked(replacement)))throw new IllegalArgumentException("Invalid password replacement.");
    JsonObject body=new JsonObject(),values=new JsonObject(),secrets=new JsonObject();
    for(String key:KEYS)values.addProperty(key,fields.get(key));
    body.addProperty("version",version);body.add("fields",values);
    if(present)secrets.addProperty("password",new String(replacement));
    body.add("secrets",secrets);JsonArray clears=new JsonArray();if(clear)clears.add("password");body.add("clearSecrets",clears);
    return body;
  }
  public static final class Diagnostic{
    public final Snapshot configuration;public final String status;
    public Diagnostic(Snapshot configuration,String status){this.configuration=configuration;this.status=status;}
  }
  public static Diagnostic diagnostic(JsonObject response)throws IOException{
    try{
      String status=response.get("status").getAsString();
      if(!Arrays.asList("VALID","INVALID").contains(status))throw new IllegalArgumentException();
      return new Diagnostic(decode(response.getAsJsonObject("configuration")),status);
    }catch(RuntimeException invalid){throw new IOException("Incomplete SMTP diagnostic response.");}
  }
  private SmtpSettingsApi(){}
}
