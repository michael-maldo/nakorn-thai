package dev.techlabs.staffplatform.auth;

import com.google.gson.*;
import dev.techlabs.staffplatform.features.paypal.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** No network/provider access and no retained replacement values. Instrumentation APK only. */
public final class FakePayPalSettingsRepository implements PayPalSettingsRepository {
  private final SessionManager sessions;
  public int reads,writes,tests,replacementLength;
  public boolean failSave,failLoad,clearRequested;
  public String environment="sandbox",clientId="fixture-public-id";
  private long version=4;
  private boolean secretConfigured=true;
  public FakePayPalSettingsRepository(SessionManager sessions){this.sessions=sessions;}
  public String sessionKey(){return sessions.adminSessionKey();}
  public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
  private PayPalSettingsApi.Snapshot snapshot(){
    return new PayPalSettingsApi.Snapshot(version,environment,clientId,"CONFIGURED","NOT_TESTED",
        "https://example.test/#/order-confirmation","DASHBOARD","DASHBOARD","DASHBOARD",
        "","","",true,false,secretConfigured,true,false);
  }
  private <T> CompletableFuture<T> denied(){
    CompletableFuture<T> future=new CompletableFuture<>();future.completeExceptionally(new IOException("Fixture unavailable"));return future;
  }
  public CompletableFuture<PayPalSettingsApi.Snapshot> load(String key){
    reads++;return key==null||!key.equals(sessionKey())||failLoad?denied():CompletableFuture.completedFuture(snapshot());
  }
  public CompletableFuture<PayPalSettingsApi.Snapshot> save(String key,long version,String env,String id,char[] secret,boolean clear){
    writes++;replacementLength=secret.length;clearRequested=clear;
    if(key==null||!key.equals(sessionKey())||failSave)return denied();
    environment=env;clientId=id;if(clear)secretConfigured=false;else if(secret.length>0)secretConfigured=true;
    this.version++;return CompletableFuture.completedFuture(snapshot());
  }
  public CompletableFuture<PayPalSettingsApi.Diagnostic> test(String key,long version){
    tests++;return key==null||!key.equals(sessionKey())?denied():CompletableFuture.completedFuture(new PayPalSettingsApi.Diagnostic(snapshot(),"VALID"));
  }
}
