package dev.techlabs.staffplatform.features.restaurantmenu;

/** A safe structural read error; contains only fixed endpoint/field paths, never response values. */
public final class MenuResponseException extends IllegalArgumentException {
  public final String endpoint, location;
  public MenuResponseException(String endpoint,String location,String expected) {
    super("GET /"+endpoint+" returned incompatible menu data at "+location+" ("+expected+"). Refresh; if this persists, report this endpoint and field.");
    this.endpoint=endpoint;this.location=location;
    dev.techlabs.staffplatform.shared.network.MenuReadDiagnostics.record(endpoint,200,
        getClass().getSimpleName(),"Incompatible response structure",location);
  }
}
