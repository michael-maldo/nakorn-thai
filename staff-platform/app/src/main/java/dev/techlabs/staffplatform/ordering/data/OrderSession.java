package dev.techlabs.staffplatform.ordering.data;

import dev.techlabs.staffplatform.identity.data.Session;
import dev.techlabs.staffplatform.identity.data.SessionManager;
import dev.techlabs.staffplatform.shared.network.ApiFailure;

/** Adapts the source monitor's principal generation to an actual verified ADMIN incarnation. */
public final class OrderSession {
  private final SessionManager sessions;private String key;private long generation;
  public OrderSession(SessionManager sessions){this.sessions=sessions;refresh();}
  private synchronized void refresh(){String next=sessions.adminSessionKey();if(!java.util.Objects.equals(key,next)){key=next;generation++;}}
  public synchronized long generation(){refresh();return generation;}
  public synchronized String key(long owner)throws java.io.IOException{
    refresh();if(key==null||owner!=generation)throw new ApiFailure(401,"Session changed.");return key;
  }
  public synchronized void assertOwner(long owner)throws java.io.IOException{key(owner);}
  public synchronized Session current(){
    refresh();if(key==null)return null;Session session=new Session();session.user=new Session.User();session.user.role="ADMIN";return session;
  }
  public AutoCloseable observe(Runnable listener){return sessions.observe(()->{refresh();listener.run();});}
}
