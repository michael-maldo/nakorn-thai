package dev.techlabs.staffplatform.features.homepage;

import java.util.*;

public final class HomePageState {
  public final boolean authorized,loading,saving,opening,needsReload,dirty;
  public final HomePageApi.Snapshot baseline;
  public final List<String> selected;
  public final String message,website;
  HomePageState(boolean authorized,boolean loading,boolean saving,boolean opening,boolean needsReload,
      HomePageApi.Snapshot baseline,List<String> selected,String message,String website){
    this.authorized=authorized;this.loading=loading;this.saving=saving;this.opening=opening;
    this.needsReload=needsReload;this.baseline=baseline;
    this.selected=Collections.unmodifiableList(new ArrayList<>(selected));
    this.dirty=baseline!=null&&!this.selected.equals(baseline.ids);
    this.message=message;this.website=website;
  }
  public boolean editable(){return authorized&&baseline!=null&&!loading&&!saving&&!opening&&!needsReload;}
  public boolean canSave(){return editable()&&dirty;}
}
