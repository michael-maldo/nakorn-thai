package dev.techlabs.staffplatform.features.restaurantmenu;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import android.util.LruCache;
import androidx.activity.OnBackPressedCallback;
import androidx.lifecycle.Lifecycle;
import dev.techlabs.staffplatform.features.restaurantmenu.combos.ComboMealsFragment;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.fragment.app.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.*;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;
import com.google.gson.*;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.FragmentRestaurantMenuBinding;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;
import java.util.*;
import java.util.concurrent.*;
import static dev.techlabs.staffplatform.features.restaurantmenu.RestaurantMenuApi.*;

/** Native master list/detail forms inside the existing shell; no live I/O in presentation. */
public final class RestaurantMenuFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentRestaurantMenuBinding binding;
  RestaurantMenuViewModel model;
  private MenuCatalogAdapter adapter;
  private MenuEditorForm form;
  private int widthBucket=-1;
  private boolean formTwo,wideTable;
  private List<String> sectionKeys=new ArrayList<>();
  private boolean rendering,renderQueued;
  private int renderedRevision=-1, renderedTab=-1;
  private MenuPhotoView photo;
  private long imageTicket;
  private final Handler main=new Handler(Looper.getMainLooper());
  private Runnable search;
  private final ExecutorService images=Executors.newSingleThreadExecutor();
  private final LruCache<String,Bitmap> cache=new LruCache<>(3);
  private OnBackPressedCallback back;
  private final ActivityResultLauncher<String[]> picker=registerForActivityResult(new ActivityResultContracts.OpenDocument(),uri->{
    if(uri!=null&&model!=null)model.imageSelected(uri.toString());
  });
  @Override public View onCreateView(@NonNull LayoutInflater inflater,ViewGroup container,Bundle saved){
    android.view.ContextThemeWrapper context=new android.view.ContextThemeWrapper(requireContext(),R.style.ThemeOverlay_MenuParity);
    binding=FragmentRestaurantMenuBinding.inflate(inflater.cloneInContext(context),container,false);return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view,Bundle saved){
    model=new ViewModelProvider(this,RestaurantMenuViewModel.factory(requireActivity().getApplication())).get(RestaurantMenuViewModel.class);
    adapter=new MenuCatalogAdapter(binding.getRoot().getContext(),id->{
      if(model.current().tab==0)model.openItem(id);else model.openCollection(id);
    });binding.menuList.setLayoutManager(new LinearLayoutManager(requireContext()));binding.menuList.setAdapter(adapter);
    DividerItemDecoration divider=new DividerItemDecoration(binding.getRoot().getContext(),DividerItemDecoration.VERTICAL);divider.setDrawable(java.util.Objects.requireNonNull(androidx.appcompat.content.res.AppCompatResources.getDrawable(binding.getRoot().getContext(),R.drawable.menu_parity_line)));binding.menuList.addItemDecoration(divider);
    binding.getRoot().addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      int width=r-l-v.getPaddingLeft()-v.getPaddingRight();
      int bucket=width<dp(340)?0:width<dp(600)?1:width<getResources().getDimensionPixelSize(R.dimen.menu_form_breakpoint)?2:width<getResources().getDimensionPixelSize(R.dimen.menu_table_breakpoint)?3:4;
      if(width>0&&bucket!=widthBucket){
        widthBucket=bucket;
        // RecyclerView may still be laying out here; apply adapter/form changes next loop.
        v.post(()->{if(binding==null||binding.getRoot()!=v||widthBucket!=bucket)return;
          formTwo=width>=getResources().getDimensionPixelSize(R.dimen.menu_form_breakpoint);wideTable=width>=getResources().getDimensionPixelSize(R.dimen.menu_table_breakpoint);
          configureWidth(width);renderedRevision=-1;render(model.current());});
      }
    });
    binding.menuTabs.addTab(binding.menuTabs.newTab().setText(R.string.menu_items));
    binding.menuTabs.addTab(binding.menuTabs.newTab().setText(R.string.menu_collections));
    binding.menuTabs.addTab(binding.menuTabs.newTab().setText(R.string.combo_meals_title));
    binding.menuTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener(){
      public void onTabSelected(TabLayout.Tab tab){if(!rendering)selectTab(tab.getPosition());}
      public void onTabUnselected(TabLayout.Tab tab){}public void onTabReselected(TabLayout.Tab tab){}
    });
    binding.menuSearch.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int after){}
      public void onTextChanged(CharSequence s,int a,int b,int c){
        if(rendering)return;if(search!=null)main.removeCallbacks(search);String q=s.toString();
        search=()->{if(binding!=null)model.query(q);};main.postDelayed(search,250);
      }public void afterTextChanged(Editable e){}
    });
    binding.menuFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
      public void onItemSelected(AdapterView<?> p,View v,int position,long id){
        if(!rendering)model.status(new String[]{"current","all","PUBLISHED","DRAFT","ARCHIVED"}[position]);
      }public void onNothingSelected(AdapterView<?> p){}
    });
    binding.menuCreate.setOnClickListener(v->{if(model.current().tab==0)model.openItem(null);else model.openCollection(null);});
    binding.menuRefresh.setOnClickListener(v->request("reload",null,null,0));
    binding.menuMessage.setOnClickListener(v->new MaterialAlertDialogBuilder(binding.getRoot().getContext()).setMessage(model.current().message).setPositiveButton(android.R.string.ok,null).show());
    binding.menuSave.setOnClickListener(v->{saveConfirmed();focusError();});
    binding.menuSectionTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener(){
      public void onTabSelected(TabLayout.Tab tab){if(!rendering&&tab.getPosition()<sectionKeys.size()){request("section:"+sectionKeys.get(tab.getPosition()),null,null,0);render(model.current());}}
      public void onTabUnselected(TabLayout.Tab tab){}public void onTabReselected(TabLayout.Tab tab){}
    });
    binding.menuCancel.setOnClickListener(v->model.cancel());
    binding.menuBack.setOnClickListener(v->request("list",null,null,0));
    back=new OnBackPressedCallback(false){
      public void handleOnBackPressed(){request("back",null,null,0);}
    };
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),back);
    model.state().observe(getViewLifecycleOwner(),state->scheduleRender());
  }
  private void scheduleRender(){
    if(binding==null||renderQueued)return;renderQueued=true;View root=binding.getRoot();
    root.post(()->{if(binding==null||binding.getRoot()!=root)return;renderQueued=false;render(model.current());});
  }
  private void render(RestaurantMenuState s){
    if(binding==null||s==null)return;
    if(binding.menuList.isComputingLayout()){binding.menuList.postOnAnimation(()->{if(model!=null)render(model.current());});return;}
    rendering=true;
    boolean combinations=s.authorized&&s.tab==RestaurantMenuViewModel.COMBINATIONS_TAB;
    binding.menuTabs.setVisibility(s.authorized?View.VISIBLE:View.GONE);
    if(binding.menuTabs.getSelectedTabPosition()!=s.tab)binding.menuTabs.getTabAt(s.tab).select();
    binding.menuCataloguePanel.setVisibility(combinations?View.GONE:View.VISIBLE);
    binding.menuCombinationsPanel.setVisibility(combinations?View.VISIBLE:View.GONE);
    showCombinations(combinations);
    if(combinations){
      binding.menuBreadcrumb.setText(getString(R.string.mp_breadcrumb,getString(R.string.combo_meals_title),""));
      back.setEnabled(false);
      rendering=false;
      return;
    }
    boolean editing=s.kind!=null,editable=s.authorized&&!s.busy&&!s.needsReload&&s.catalog!=null;
    binding.menuProgress.setVisibility(s.busy?View.VISIBLE:View.GONE);
    binding.menuMessage.setText(s.message);binding.menuMessage.setVisibility(s.message.isEmpty()?View.GONE:View.VISIBLE);
    binding.menuMessage.setBackgroundColor(binding.getRoot().getContext().getColor(s.message.equals("Menu saved.")?R.color.menu_success:s.needsReload||s.catalog!=null&&s.catalog.optionsError!=null?R.color.menu_warning_surface:R.color.menu_error_surface));
    binding.menuMessage.setTextColor(binding.getRoot().getContext().getColor(s.message.equals("Menu saved.")?R.color.menu_accent:R.color.menu_ink));
    binding.menuDirty.setVisibility(s.dirty?View.VISIBLE:View.GONE);
    String title=getString(s.tab==0?R.string.mp_items_heading:R.string.mp_collections_heading);
    if(editing){
      if(s.itemId!=null){JsonObject row=find(array(s.catalog.menu,"items"),s.itemId);title=value(row==null?s.draft:row,"name");}
      else if(s.collectionId!=null){JsonObject row=model.collectionRow();title=value(row==null?s.draft:row.getAsJsonObject("collection").getAsJsonObject("data"),"name");}
      else title=getString(s.tab==0?R.string.menu_create_item:R.string.menu_create_collection);
    }
    binding.menuPageTitle.setText(title);
    binding.menuBreadcrumb.setText(getString(R.string.mp_breadcrumb,getString(s.tab==0?R.string.menu_items:R.string.menu_collections),editing?" / "+title:""));
    if(!binding.menuSearch.getText().toString().equals(s.query)&&(renderedTab!=s.tab||!binding.menuSearch.hasFocus()))binding.menuSearch.setText(s.query);
    renderedTab=s.tab;
    binding.menuSearchWrap.setHint(s.tab==0?R.string.mp_search_items:R.string.mp_search_collections);
    binding.menuFilter.setSelection(Arrays.asList("current","all","PUBLISHED","DRAFT","ARCHIVED").indexOf(s.status));
    binding.menuFilterWrap.setVisibility(s.tab==0?View.VISIBLE:View.GONE);
    binding.menuCreate.setText(s.tab==0?R.string.menu_create_item:R.string.menu_create_collection);
    binding.menuCreate.setEnabled(s.canCreate());binding.menuRefresh.setEnabled(s.authorized&&!s.busy);
    binding.menuListPanel.setVisibility(editing?View.GONE:View.VISIBLE);
    binding.menuDetailScroll.setVisibility(editing?View.VISIBLE:View.GONE);
    adapter.mode(wideTable,s.tab==1);adapter.header(binding.menuTableHeader);
    if(!editing){
      List<MenuCatalogAdapter.Row> rows=adapter.rows(s);adapter.submitList(rows);
      binding.menuEmpty.setVisibility(rows.isEmpty()?View.VISIBLE:View.GONE);
      binding.menuEmpty.setText(getString(R.string.mp_empty,getString(s.tab==0?(s.catalog!=null&&array(s.catalog.menu,"items").isEmpty()?R.string.mp_no_items:R.string.mp_no_matching_items):R.string.mp_no_collections),getString(s.tab==0?R.string.mp_empty_items_hint:R.string.mp_empty_collections_hint)));
      int total=s.catalog==null?0:s.tab==0?array(s.catalog.menu,"items").size():s.catalog.collections.size();
      binding.menuCount.setText(getString(R.string.menu_count,rows.size(),total));
    }else{
      configureSections(s);
      boolean panel=!(s.kind.equals("item")&&Arrays.asList("options","images").contains(s.section))
          &&!(s.kind.equals("collection")&&Arrays.asList("items","categories").contains(s.section));
      binding.menuFormPanel.setVisibility(panel?View.VISIBLE:View.GONE);
      if(renderedRevision!=s.formRevision){
        renderedRevision=s.formRevision;imageTicket++;photo=null;binding.menuFields.removeAllViews();binding.menuRelated.removeAllViews();
        binding.menuDetailTitle.setText(sectionTitle(s));
        form=new MenuEditorForm(this,binding.menuFields,s);form.build();related(s);
      }
      enable(binding.menuFields,editable);
      View member=binding.menuFields.findViewWithTag("menu.field.itemId");
      if(member!=null&&s.draft.has("version"))member.setEnabled(false);
      View max=binding.menuFields.findViewWithTag("menu.field.maxSelections");
      if(max!=null&&Boolean.parseBoolean(value(s.draft,"_single")))max.setEnabled(false);
      enable(binding.menuRelated,editable&&!s.dirty);
      binding.menuSave.setText(saveTitle(s));binding.menuSave.setEnabled(editable&&s.dirty);
      binding.menuCancel.setEnabled(!s.busy);binding.menuBack.setEnabled(!s.busy);
      binding.menuMeta.setText(meta(s));binding.menuMeta.setVisibility(s.itemId!=null||s.collectionId!=null?View.VISIBLE:View.GONE);binding.menuBack.setText(getString(R.string.mp_back,getString(s.tab==0?R.string.menu_items:R.string.menu_collections)));
      if(form!=null)form.render(s);updatePhotoFocus();
    }
    if(!s.authorized){imageTicket++;cache.evictAll();if(photo!=null)photo.photo(null);}
    back.setEnabled(s.authorized&&(editing||s.busy));rendering=false;
  }
  private void configureSections(RestaurantMenuState s){
    List<String> keys=s.itemId!=null?Arrays.asList("overview","pricing","options","collections","images")
        :s.collectionId!=null?Arrays.asList("overview","items","categories","availability"):Collections.emptyList();
    if(!keys.equals(sectionKeys)){
      sectionKeys=new ArrayList<>(keys);binding.menuSectionTabs.removeAllTabs();
      for(String key:keys)binding.menuSectionTabs.addTab(binding.menuSectionTabs.newTab().setText(sectionName(key)).setTag(key));
    }
    binding.menuSectionTabs.setVisibility(keys.isEmpty()?View.GONE:View.VISIBLE);
    int index=keys.indexOf(s.section);if(index>=0&&binding.menuSectionTabs.getSelectedTabPosition()!=index)binding.menuSectionTabs.getTabAt(index).select();
  }
  private int sectionName(String key){
    switch(key){case "pricing":return R.string.mp_pricing;case "options":return R.string.mp_options;case "collections":return R.string.menu_collections;
      case "images":return R.string.mp_images;case "items":return R.string.menu_items;case "categories":return R.string.mp_categories;
      case "availability":return R.string.mp_availability;default:return R.string.mp_overview;}
  }
  private String sectionTitle(RestaurantMenuState s){
    switch(s.kind){
      case "item":return getString(s.section.equals("pricing")?R.string.mp_pricing_heading:s.section.equals("collections")?R.string.mp_membership_heading:R.string.mp_item_overview);
      case "collection":return getString(s.section.equals("availability")?R.string.mp_availability:R.string.mp_collection_overview);
      case "assignment":return getString(R.string.mp_edit_prices);case "newGroup":return getString(R.string.menu_new_group);
      case "choice":return getString(R.string.mp_choose_choice);case "image":return getString(R.string.menu_image);
      case "placement":return getString(R.string.menu_placements);case "membership":return getString(R.string.menu_memberships);default:return getString(R.string.menu_schedules);
    }
  }
  private int saveTitle(RestaurantMenuState s){
    switch(s.kind){
      case "item":return s.itemId==null?R.string.mp_create_save:R.string.menu_save;
      case "collection":return s.collectionId==null?R.string.menu_create_collection:s.section.equals("availability")?R.string.mp_save_availability:R.string.mp_save_overview;
      case "assignment":return R.string.mp_save_options;case "newGroup":return R.string.mp_create_group_save;case "choice":return R.string.mp_save_choice;
      case "image":return R.string.mp_save_photo;case "membership":return R.string.mp_save_membership;case "placement":return R.string.mp_save_placement;default:return R.string.mp_save_schedule;
    }
  }
  private String meta(RestaurantMenuState s){
    JsonObject collection=model.collectionRow();
    JsonObject row=s.itemId!=null?find(array(s.catalog.menu,"items"),s.itemId):collection!=null?collection.getAsJsonObject("collection").getAsJsonObject("data"):s.draft;
    return value(row,"status")+" · "+(s.itemId!=null?getString(Boolean.parseBoolean(value(row,"available"))?R.string.menu_enabled:R.string.menu_unavailable):getString(Boolean.parseBoolean(value(row,"active"))?R.string.mp_active:R.string.mp_inactive))+(collection==null?"":" · "+array(collection,"memberships").size()+" items");
  }
  boolean twoColumns(){return formTwo;}
  private void configureWidth(int width){
    boolean horizontal=width>=dp(600),tiny=width<dp(340);
    boolean shortWindow=binding.getRoot().getHeight()<dp(400);
    binding.menuBreadcrumb.setVisibility(shortWindow?View.GONE:View.VISIBLE);
    binding.menuHeading.getChildAt(0).setVisibility(shortWindow?View.GONE:View.VISIBLE);
    binding.menuPageTitle.setTextSize(shortWindow?22:28);
    binding.menuHeader.setPadding(0,dp(shortWindow?2:12),0,dp(shortWindow?2:12));
    binding.menuHeader.setOrientation(width<dp(380)?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
    binding.menuHeading.setLayoutParams(new LinearLayout.LayoutParams(width<dp(380)?-1:0,-2,width<dp(380)?0:1));
    binding.menuToolbar.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
    binding.menuSearchWrap.setLayoutParams(new LinearLayout.LayoutParams(horizontal?0:-1,-2,horizontal?1:0));
    binding.menuToolbarActions.setLayoutParams(new LinearLayout.LayoutParams(horizontal?-2:-1,-2));
    binding.menuToolbarActions.setOrientation(tiny?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams filter=new LinearLayout.LayoutParams(tiny?-1:horizontal?dp(170):0,-2,!tiny&&!horizontal?1:0);
    filter.setMarginStart(horizontal?dp(12):0);binding.menuFilterWrap.setLayoutParams(filter);
    binding.menuCreate.setLayoutParams(new LinearLayout.LayoutParams(tiny?-1:-2,-2));
  }
  private void focusError(){
    if(model.current().errors.isEmpty())return;
    String key=model.current().errors.keySet().iterator().next();View target=binding.menuFields.findViewWithTag("menu.field."+key);
    if(target!=null)binding.menuDetailScroll.post(()->{if(binding!=null)target.requestRectangleOnScreen(new android.graphics.Rect(0,0,target.getWidth(),target.getHeight()),true);});
  }
  void heading(LinearLayout parent,String value){
    TextView text=new TextView(parent.getContext());text.setText(value);text.setTextSize(18);text.setTypeface(null,android.graphics.Typeface.BOLD);
    text.setPadding(0,dp(16),0,dp(8));parent.addView(text);
  }
  void availabilitySummary(LinearLayout parent,RestaurantMenuState s){
    JsonObject row=model.collectionRow();if(row==null)return;
    LinearLayout panel=new LinearLayout(parent.getContext());panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(16),dp(16),dp(16),dp(16));panel.setBackgroundColor(parent.getContext().getColor(R.color.menu_success));parent.addView(panel);
    heading(panel,getString(R.string.mp_effective_availability));
    label(panel,MenuCatalogAdapter.availability(row.getAsJsonObject("orderingAvailability")));
    label(panel,"Collection rules: "+MenuCatalogAdapter.availability(row.getAsJsonObject("availability")));
    label(panel,"Restaurant: "+(Boolean.parseBoolean(value(row,"restaurantOpen"))?"Open":"Closed")+" · "+value(row,"restaurantTimezone"));
    String checked=value(row.getAsJsonObject("availability"),"evaluatedAt");
    if(!checked.isEmpty())label(panel,"Checked "+checked+" ("+value(row,"restaurantTimezone")+")");
  }
  private void enable(View view,boolean enabled){
    enabled=enabled&&!Boolean.TRUE.equals(view.getTag(R.id.menuRelated));
    view.setEnabled(enabled);if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)enable(((ViewGroup)view).getChildAt(i),enabled);
  }
  int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
  void label(LinearLayout parent,String text){
    TextView label=new TextView(parent.getContext());label.setText(text);label.setTextSize(14);label.setTextColor(parent.getContext().getColor(R.color.menu_muted));label.setPadding(0,dp(6),0,dp(10));parent.addView(label);
  }
  void button(LinearLayout parent,int title,String tag,Runnable click){
    MaterialButton button=new MaterialButton(parent.getContext());button.setText(title);button.setTag(tag);
    parent.addView(button,new LinearLayout.LayoutParams(-2,-2));button.setOnClickListener(v->click.run());
  }
  private void related(RestaurantMenuState s){new MenuRelatedPanels(this,binding.menuRelated,s).render();}
  void reload(){request("reload",null,null,0);}
  void remove(String path,long version){confirm("delete",null,path,version);}
  void choose(String action,String group){
    if(getChildFragmentManager().isStateSaved())return;
    Bundle args=new Bundle();args.putString("action",action);args.putString("group",group);
    Choice dialog=new Choice();dialog.setArguments(args);dialog.show(getChildFragmentManager(),"menu.choice");
  }
  public static final class Choice extends DialogFragment{
    @NonNull @Override public Dialog onCreateDialog(Bundle saved){
      RestaurantMenuFragment host=(RestaurantMenuFragment)requireParentFragment();RestaurantMenuState s=host.model.current();
      String action=requireArguments().getString("action"),groupId=requireArguments().getString("group");
      List<String> names=new ArrayList<>();List<JsonObject> resources=new ArrayList<>();List<String> ids=new ArrayList<>();
      if(action.equals("reuse")){
        if(s.catalog!=null&&s.catalog.groups!=null)for(JsonElement e:s.catalog.groups){
          JsonObject g=e.getAsJsonObject().getAsJsonObject("group");
          if(find(s.assignments,id(g))==null&&Boolean.parseBoolean(value(g.getAsJsonObject("data"),"active"))){names.add(value(g.getAsJsonObject("data"),"name"));ids.add(id(g));}
        }
      }else{
        names.add(getString(R.string.menu_shared_choice));resources.add(null);
        if(s.catalog!=null&&s.catalog.groups!=null)for(JsonElement e:s.catalog.groups){
          JsonObject g=e.getAsJsonObject();if(id(g.getAsJsonObject("group")).equals(groupId))for(JsonElement o:array(g,"options")){resources.add(o.getAsJsonObject());names.add(value(o.getAsJsonObject().getAsJsonObject("data"),"name"));}
        }
      }
      return new MaterialAlertDialogBuilder(host.binding.getRoot().getContext()).setTitle(action.equals("reuse")?R.string.mp_choose_group:R.string.mp_choose_choice)
          .setItems(names.toArray(new String[0]),(dialog,index)->{
            if(action.equals("reuse"))host.model.child("assignment",null,ids.get(index));else host.model.child("choice",resources.get(index),groupId);
          }).setNegativeButton(R.string.menu_cancel,null).create();
    }
  }
  void buildImage(LinearLayout parent,RestaurantMenuState s){
    button(parent,R.string.menu_choose_image,"menu.chooseImage",()->picker.launch(new String[]{"image/jpeg","image/png"}));
    photo=new MenuPhotoView(requireContext());photo.setContentDescription(getString(R.string.menu_preview));parent.addView(photo,new LinearLayout.LayoutParams(Math.min(dp(360),Math.max(dp(120),binding.menuDetailScroll.getWidth()-dp(32))),-2));
    parent.post(()->{if(binding!=null&&photo!=null){photo.getLayoutParams().width=Math.min(dp(360),parent.getWidth());photo.requestLayout();}});
    String uri=s.imageUri,path=value(s.draft,"url");long ticket=++imageTicket;
    if(uri==null&&path.isEmpty()){label(parent,getString(R.string.menu_no_image));return;}
    String cacheKey=uri==null?path:uri;Bitmap cached=cache.get(cacheKey);
    if(cached!=null){photo.photo(cached);return;}
    android.content.ContentResolver resolver=requireContext().getContentResolver();
    CompletableFuture<byte[]> bytes=uri==null?model.image(path):CompletableFuture.supplyAsync(()->{
      try{return MenuImageFiles.read(resolver,Uri.parse(uri)).bytes;}catch(Exception failure){throw new CompletionException(failure);}
    },images);
    bytes.thenApplyAsync(data->{try{return MenuImageFiles.preview(data);}catch(Exception e){throw new CompletionException(e);}},images)
        .whenComplete((bitmap,error)->main.post(()->{
          if(binding==null||ticket!=imageTicket||!model.current().authorized)return;
          if(error==null){cache.put(cacheKey,bitmap);photo.photo(bitmap);}else label(parent,getString(R.string.menu_image_error));
        }));
  }
  void updatePhotoFocus(){
    if(photo==null||model.current().draft==null)return;JsonObject d=model.current().draft;
    try{photo.focus(Float.parseFloat(value(d,"focusX")),Float.parseFloat(value(d,"focusY")),Float.parseFloat(value(d,"zoom")),Float.parseFloat(value(d,"rotation")));}catch(NumberFormatException ignored){}
  }
  private void saveConfirmed(){
    if(!model.current().kind.equals("image")){model.save();return;}
    String uri=model.current().imageUri;
    if(uri==null){model.upload(null,null);return;}
    android.content.ContentResolver resolver=requireContext().getContentResolver();
    model.uploadPrepared(CompletableFuture.supplyAsync(()->{
      try{return MenuImageFiles.read(resolver,Uri.parse(uri));}catch(Exception failure){throw new CompletionException(failure);}
    },images));
  }
  private void request(String action,String destination,String path,long version){
    RestaurantMenuState s=model.current();if(s.busy){Toast.makeText(requireContext(),R.string.menu_busy,Toast.LENGTH_SHORT).show();return;}
    if(s.dirty){confirm(action,destination,path,version);return;}confirmed(action,destination,path,version);
  }
  private void selectTab(int position){
    RestaurantMenuState state=model.current();
    if(!state.authorized)return;
    if(state.tab==RestaurantMenuViewModel.COMBINATIONS_TAB){
      ComboMealsFragment combo=combinations();
      if(combo==null||!combo.confirmLeave(()->model.tab(position)))model.tab(position);
    }else{
      if(search!=null)main.removeCallbacks(search);
      model.query(binding.menuSearch.getText().toString());
      request("tab:"+position,null,null,0);
    }
    render(model.current());
  }
  private ComboMealsFragment combinations(){
    return (ComboMealsFragment)getChildFragmentManager().findFragmentById(R.id.menuCombinationsPanel);
  }
  private void showCombinations(boolean show){
    var manager=getChildFragmentManager();
    if(manager.isStateSaved())return;
    ComboMealsFragment combo=combinations();
    if(combo==null&&show){
      manager.beginTransaction().setReorderingAllowed(true)
          .add(R.id.menuCombinationsPanel,new ComboMealsFragment()).commitNow();
    }else if(combo!=null&&combo.isHidden()==show){
      var transaction=manager.beginTransaction().setReorderingAllowed(true);
      if(show)transaction.show(combo).setMaxLifecycle(combo,Lifecycle.State.RESUMED);
      else transaction.hide(combo).setMaxLifecycle(combo,Lifecycle.State.STARTED);
      transaction.commitNow();
    }
  }
  @Override public boolean confirmNavigation(String destination){
    ComboMealsFragment combo=combinations();
    if(model.current().tab==RestaurantMenuViewModel.COMBINATIONS_TAB&&combo!=null)
      return combo.confirmNavigation(destination);
    if(model.current().busy||model.current().dirty){request("navigate",destination,null,0);return true;}return false;
  }
  private void confirm(String action,String destination,String path,long version){
    if(getChildFragmentManager().isStateSaved()||getChildFragmentManager().findFragmentByTag("menu.confirm")!=null)return;
    Bundle args=new Bundle();args.putString("action",action);args.putString("destination",destination);args.putString("path",path);args.putLong("version",version);
    Confirmation dialog=new Confirmation();dialog.setArguments(args);dialog.show(getChildFragmentManager(),"menu.confirm");
  }
  private void confirmed(String action,String destination,String path,long version){
    if(!model.current().authorized||model.current().busy)return;
    if(action.equals("save")){saveConfirmed();return;}
    if(action.equals("delete")){model.remove(path,version);return;}
    if(action.startsWith("section:")){model.discardToSection(action.substring(8));return;}
    if(action.startsWith("tab:")){model.backToList();model.tab(Integer.parseInt(action.substring(4)));return;}
    if(action.equals("back")&&!Arrays.asList("item","collection").contains(model.current().kind)){model.discardToSection(model.current().section);return;}
    model.discard();
    if(action.equals("reload"))model.load();
    if(action.equals("list")||action.equals("back"))model.backToList();
    if(action.equals("navigate"))new ViewModelProvider(requireActivity()).get(MainViewModel.class).selectNavigation(destination);
  }
  public static final class Confirmation extends DialogFragment{
    @NonNull @Override public Dialog onCreateDialog(Bundle saved){
      Bundle args=requireArguments();String action=args.getString("action","");
      boolean change=action.equals("save")||action.equals("delete");
      RestaurantMenuFragment host=(RestaurantMenuFragment)requireParentFragment();
      return new MaterialAlertDialogBuilder(host.binding.getRoot().getContext()).setTitle(change?R.string.menu_confirm_title:R.string.menu_discard_title)
          .setMessage(action.equals("save")?R.string.menu_confirm_save:action.equals("delete")?R.string.menu_confirm_remove:R.string.menu_discard_message)
          .setNegativeButton(change?R.string.mp_keep:R.string.menu_stay,null).setPositiveButton(change?R.string.mp_confirm_remove:R.string.menu_discard,(d,w)->{
            Fragment parent=getParentFragment();if(parent instanceof RestaurantMenuFragment)((RestaurantMenuFragment)parent)
                .confirmed(action,args.getString("destination"),args.getString("path"),args.getLong("version"));
          }).create();
    }
  }
  @Override public void onDestroyView(){
    if(search!=null)main.removeCallbacks(search);imageTicket++;binding.menuList.setAdapter(null);binding=null;photo=null;renderedRevision=-1;renderQueued=false;widthBucket=-1;super.onDestroyView();
  }
  @Override public void onDestroy(){images.shutdownNow();cache.evictAll();super.onDestroy();}
}
