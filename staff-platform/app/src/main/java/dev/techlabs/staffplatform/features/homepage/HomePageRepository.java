package dev.techlabs.staffplatform.features.homepage;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import dev.techlabs.staffplatform.features.businesssettings.BusinessSettingsApi;
import dev.techlabs.staffplatform.identity.data.SessionManager;

/** Uses the existing ADMIN grant, session incarnation, bearer, cookies and CSRF transport. */
public interface HomePageRepository {
  String sessionKey();
  AutoCloseable observeSession(Runnable listener);
  CompletableFuture<HomePageApi.Snapshot> load(String key);
  CompletableFuture<HomePageApi.Snapshot> save(String key,HomePageApi.Snapshot baseline,List<String> ids);
  CompletableFuture<String> website(String key);
  final class Backend implements HomePageRepository {
    private final SessionManager sessions;
    public Backend(SessionManager sessions){this.sessions=sessions;}
    public String sessionKey(){return sessions.adminSessionKey();}
    public AutoCloseable observeSession(Runnable listener){return sessions.observe(listener);}
    public CompletableFuture<HomePageApi.Snapshot> load(String key){
      return sessions.authorized(key,(api,bearer)->HomePageApi.decode(
          api.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,bearer,null,()->key.equals(sessions.adminSessionKey()))));
    }
    public CompletableFuture<HomePageApi.Snapshot> save(String key,HomePageApi.Snapshot baseline,List<String> ids){
      return sessions.authorized(key,(api,bearer)->HomePageApi.decode(
          api.protectedJson(HomePageApi.PATH,HomePageApi.CSRF,bearer,HomePageApi.update(baseline,ids),
              ()->key.equals(sessions.adminSessionKey()))));
    }
    public CompletableFuture<String> website(String key){
      return sessions.authorized(key,(api,bearer)->BusinessSettingsApi.decode(
          api.protectedJson(BusinessSettingsApi.PATH,BusinessSettingsApi.CSRF,bearer,null,
              ()->key.equals(sessions.adminSessionKey()))).fields.get("businessWebsiteUrl"));
    }
  }
}
