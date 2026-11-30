package dev.techlabs.staffplatform.features.homepage;

import com.google.gson.*;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Instrumentation-only, in-memory fixture. */
public final class FakeHomePageRepository implements HomePageRepository {
  public static final String A="00000000-0000-0000-0000-000000000001",B="00000000-0000-0000-0000-000000000002",C="00000000-0000-0000-0000-000000000003";
  private final SessionManager sessions;
  public volatile int reads,writes;
  public volatile boolean failLoad,failSave;
  public CompletableFuture<HomePageApi.Snapshot> pendingLoad;
  public HomePageApi.Snapshot saved;public JsonObject body;
  public FakeHomePageRepository(SessionManager sessions){
    this.sessions=sessions;
    try{saved=HomePageApi.decode(JsonParser.parseString("{\"version\":4,\"collectionIds\":[\""+A+"\"],\"collections\":[{\"id\":\""+A+"\",\"name\":\"Fixture menu\",\"status\":\"PUBLISHED\"},{\"id\":\""+B+"\",\"name\":\"Fixture specials\",\"status\":\"DRAFT\"},{\"id\":\""+C+"\",\"name\":\"Fixture lunch\",\"status\":\"PUBLISHED\"}]}").getAsJsonObject());}
    catch(IOException invalid){throw new AssertionError(invalid);}
  }
  public String sessionKey(){return sessions.adminSessionKey();}
  public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
  public CompletableFuture<HomePageApi.Snapshot> load(String key){
    reads++;if(key==null||!key.equals(sessionKey())||failLoad)return CompletableFuture.failedFuture(new IOException("Fixture load failure"));
    return pendingLoad==null?CompletableFuture.completedFuture(saved):pendingLoad;
  }
  public CompletableFuture<HomePageApi.Snapshot> save(String key,HomePageApi.Snapshot baseline,List<String> ids){
    writes++;if(key==null||!key.equals(sessionKey())||failSave)return CompletableFuture.failedFuture(new IOException("Fixture save failure"));
    body=HomePageApi.update(baseline,ids);saved=new HomePageApi.Snapshot(baseline.version+1,ids,baseline.choices);
    return CompletableFuture.completedFuture(saved);
  }
  public CompletableFuture<String> website(String key){return CompletableFuture.completedFuture("https://example.test/");}
}
