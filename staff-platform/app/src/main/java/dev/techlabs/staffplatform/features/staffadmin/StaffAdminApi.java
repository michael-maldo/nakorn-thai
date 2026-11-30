package dev.techlabs.staffplatform.features.staffadmin;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Maps only the public User DTO; password hashes never enter the model. */
public final class StaffAdminApi {
  public static final String PATH="api/identity/users",CSRF="api/identity/csrf";
  public static final List<String> ROLES=Collections.unmodifiableList(Arrays.asList("FOH","BOH","ADMIN"));
  public static final class Account {
    public final String id,username,role;public final boolean enabled;public final long version;
    public Account(String id,String username,String role,boolean enabled,long version){
      this.id=id;this.username=username;this.role=role;this.enabled=enabled;this.version=version;
    }
  }
  private static String string(JsonObject o,String name){
    JsonElement e=o.get(name);if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isString())throw new IllegalArgumentException();return e.getAsString();
  }
  public static List<Account> decode(JsonArray array)throws IOException{
    try{
      if(array==null)throw new IllegalArgumentException();List<Account> list=new ArrayList<>();Set<String> ids=new HashSet<>(),names=new HashSet<>();
      for(JsonElement entry:array){
        JsonObject o=entry.getAsJsonObject();String id=UUID.fromString(string(o,"id")).toString(),username=string(o,"username"),role=string(o,"role");
        JsonElement enabled=o.get("enabled"),version=o.get("version");
        if(!username.matches("[a-z0-9][a-z0-9._-]{2,49}")||!ROLES.contains(role)||!ids.add(id)||!names.add(username)
            ||enabled==null||!enabled.isJsonPrimitive()||!enabled.getAsJsonPrimitive().isBoolean()
            ||version==null||!version.isJsonPrimitive()||!version.getAsJsonPrimitive().isNumber()
            ||!version.getAsString().matches("0|[1-9][0-9]*"))throw new IllegalArgumentException();
        list.add(new Account(id,username,role,enabled.getAsBoolean(),Long.parseLong(version.getAsString())));
      }
      return Collections.unmodifiableList(list);
    }catch(RuntimeException invalid){throw new IOException("Invalid staff accounts response. Reload or contact an administrator.",invalid);}
  }
  public static String validate(String username,String role,boolean create,char[] password){
    if(create&&(username==null||!username.matches("[a-z0-9][a-z0-9._-]{2,49}")))
      return "Username must be 3–50 lowercase letters, digits, dots, underscores or hyphens, starting with a letter or digit.";
    if(!ROLES.contains(role))return "Choose a valid staff role.";
    String secret=password==null?"":new String(password);
    if(create&&secret.isBlank())return "Enter a password.";
    if(!secret.isBlank()&&(secret.length()<12||secret.length()>72||secret.getBytes(StandardCharsets.UTF_8).length>72))
      return "Password must be at least 12 characters and at most 72 UTF-8 bytes.";
    return null;
  }
  public static JsonObject request(Account original,String username,String role,boolean enabled,char[] password){
    String error=validate(username,role,original==null,password);if(error!=null)throw new IllegalArgumentException(error);
    JsonObject body=new JsonObject();body.addProperty("role",role);
    if(original==null)body.addProperty("username",username);
    else{body.addProperty("version",original.version);body.addProperty("enabled",enabled);}
    String secret=password==null?"":new String(password);
    if(original==null||!secret.isBlank())body.addProperty("password",secret);
    return body;
  }
  private StaffAdminApi(){}
}
