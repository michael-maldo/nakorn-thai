package dev.techlabs.staffplatform.features.staffadmin;
import java.util.*;
public final class StaffAdminState {
  public final boolean authorized,loading,saving,needsReload,editing,creating,enabled,passwordEntered,dirty;
  public final List<StaffAdminApi.Account> accounts;
  public final StaffAdminApi.Account original;
  public final String username,role,message;
  StaffAdminState(boolean authorized,boolean loading,boolean saving,boolean needsReload,
      List<StaffAdminApi.Account> accounts,StaffAdminApi.Account original,boolean editing,
      String username,String role,boolean enabled,boolean passwordEntered,String message){
    this.authorized=authorized;this.loading=loading;this.saving=saving;this.needsReload=needsReload;
    this.accounts=accounts==null?null:Collections.unmodifiableList(new ArrayList<>(accounts));
    this.original=original;this.editing=editing;this.creating=editing&&original==null;
    this.username=username;this.role=role;this.enabled=enabled;this.passwordEntered=passwordEntered;this.message=message;
    this.dirty=editing&&(creating?!username.isEmpty()||!role.equals("FOH")||passwordEntered:
        !role.equals(original.role)||enabled!=original.enabled||passwordEntered);
  }
  public boolean editable(){return authorized&&!loading&&!saving&&!needsReload&&accounts!=null;}
}
