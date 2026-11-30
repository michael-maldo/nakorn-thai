package dev.techlabs.staffplatform.features.paypal;

import android.app.Dialog;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.fragment.app.*;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.*;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;
import java.util.*;

public final class PayPalSettingsFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentPaypalSettingsBinding binding;
  private PaypalContentsBinding contents;
  private PayPalSettingsViewModel model;
  private OnBackPressedCallback back;
  private boolean rendering;
  private int secretRevision=-1;
  private final List<View> headers=new ArrayList<>(), bodies=new ArrayList<>();
  private final List<ImageView> chevrons=new ArrayList<>();
  @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle saved) {
    binding=FragmentPaypalSettingsBinding.inflate(inflater,container,false); return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view, Bundle saved){
    model=new ViewModelProvider(this,PayPalSettingsViewModel.factory(requireActivity().getApplication()))
        .get(PayPalSettingsViewModel.class);
    contents=PaypalContentsBinding.inflate(getLayoutInflater());
    View[] blocks={contents.paypalStatusBlock,contents.paypalEnvironmentBlock,contents.paypalCredentialsBlock,
        contents.paypalCheckoutBlock,contents.paypalDiagnosticsBlock};
    String[] titles=getResources().getStringArray(R.array.pp_sections);
    String[] subtitles=getResources().getStringArray(R.array.pp_descriptions);
    for(int i=0;i<blocks.length;i++){
      View row=getLayoutInflater().inflate(R.layout.item_business_section,binding.paypalSections,false);
      TextView title=row.findViewById(R.id.businessSectionTitle); title.setText(titles[i]);
      androidx.core.view.ViewCompat.setAccessibilityHeading(title,true);
      ((TextView)row.findViewById(R.id.businessSectionDescription)).setText(subtitles[i]);
      View header=row.findViewById(R.id.businessSectionHeader); header.setTag("paypal.section."+i);
      final int section=i; header.setOnClickListener(v->model.toggleSection(section));
      LinearLayout body=row.findViewById(R.id.businessSectionBody);
      ((ViewGroup)blocks[i].getParent()).removeView(blocks[i]); body.addView(blocks[i]);
      headers.add(header); bodies.add(body); chevrons.add(row.findViewById(R.id.businessSectionChevron));
      binding.paypalSections.addView(row);
    }
    contents.paypalSecret.setSaveFromParentEnabled(false);
    contents.paypalSecret.setLongClickable(false);
    watch(contents.paypalClientId,false);
    watch(contents.paypalSecret,true);
    contents.paypalEnvironment.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
      public void onNothingSelected(AdapterView<?> parent){}
      public void onItemSelected(AdapterView<?> parent, View item,int position,long id){
        String selected=position==0?"sandbox":"live";
        if(!rendering && !selected.equals(model.current().environment)) model.editEnvironment(selected);
      }
    });
    contents.paypalReplace.setOnClickListener(v->model.replaceSecret());
    contents.paypalClear.setOnCheckedChangeListener((v,checked)->{if(!rendering)model.clearExisting(checked);});
    binding.paypalSave.setOnClickListener(v->confirm("save",null));
    binding.paypalCancel.setOnClickListener(v->model.cancel());
    binding.paypalReload.setOnClickListener(v->{if(model.current().dirty)confirm("reload",null);else model.load();});
    contents.paypalTest.setOnClickListener(v->confirm("test",null));
    back=new OnBackPressedCallback(false){
      public void handleOnBackPressed(){
        if(model.current().busy){busyNotice();return;} confirm("back",null);
      }
    };
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),back);
    model.state().observe(getViewLifecycleOwner(),this::render);
  }
  private void watch(android.widget.EditText edit, boolean secret){
    edit.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence s,int start,int before,int count){
        if(rendering)return;
        if(!secret){model.editClientId(s.toString());return;}
        char[] buffer=new char[s.length()]; TextUtils.getChars(s,0,s.length(),buffer,0);
        boolean present=false;for(char c:buffer)if(!Character.isWhitespace(c)){present=true;break;}
        boolean valid=buffer.length<=4096 && !PayPalSettingsViewModel.masked(buffer);
        Arrays.fill(buffer,'\0'); model.secretEdited(present,valid);
      }
    });
  }
  private String source(String value){return getString("DASHBOARD".equals(value)?R.string.pp_source_dashboard:R.string.pp_source_environment);}
  private String recorded(String value){return value.isEmpty()?getString(R.string.pp_never):value;}
  private void render(PayPalSettingsState state){
    if(binding==null)return;
    rendering=true;
    if(secretRevision!=state.secretRevision){contents.paypalSecret.setText("");secretRevision=state.secretRevision;}
    boolean editable=state.authorized && !state.busy && state.configuration!=null;
    if(!contents.paypalClientId.getText().toString().equals(state.clientId))contents.paypalClientId.setText(state.clientId);
    contents.paypalEnvironment.setSelection("live".equals(state.environment)?1:0);
    contents.paypalEnvironment.setEnabled(editable); contents.paypalIdInput.setEnabled(editable);
    PayPalSettingsApi.Snapshot c=state.configuration;
    boolean secretOpen=c!=null && (!c.secretConfigured || state.replacing) && !state.clearing;
    contents.paypalSecretInput.setVisibility(secretOpen?View.VISIBLE:View.GONE);
    contents.paypalSecretInput.setEnabled(editable && c.encryptionAvailable);
    contents.paypalReplace.setVisibility(c!=null && c.secretConfigured && !state.replacing?View.VISIBLE:View.GONE);
    contents.paypalReplace.setEnabled(editable && c.encryptionAvailable);
    contents.paypalClear.setEnabled(editable);contents.paypalClear.setChecked(state.clearing);
    contents.paypalTest.setEnabled(state.canTest);
    contents.paypalEncryptionNotice.setVisibility(c!=null && !c.encryptionAvailable?View.VISIBLE:View.GONE);
    if(c!=null){
      contents.paypalStatus.setText(getString(R.string.pp_status,c.state.replace('_',' '),
          getString(c.enabled?R.string.pp_enabled:R.string.pp_disabled),c.validation.replace('_',' '),
          recorded(c.testedAt),recorded(c.updatedAt),recorded(c.updatedBy)));
      contents.paypalEnvironmentSource.setText(getString(R.string.pp_environment_source,source(c.environmentSource)));
      contents.paypalIdSource.setText(getString(R.string.pp_id_source,source(c.clientIdSource)));
      contents.paypalSecretStatus.setText(getString(R.string.pp_secret_status,
          getString(c.secretConfigured?R.string.pp_configured:R.string.pp_not_configured),source(c.secretSource)));
      contents.paypalReturnUrl.setText(c.returnUrl);
      contents.paypalCheckout.setText(getString(R.string.pp_checkout,getString(c.checkoutOffered?R.string.pp_enabled:R.string.pp_disabled)));
    }else{
      contents.paypalStatus.setText("");contents.paypalSecretStatus.setText("");contents.paypalReturnUrl.setText("");
      contents.paypalCheckout.setText("");contents.paypalEnvironmentSource.setText("");contents.paypalIdSource.setText("");
    }
    String[] titles=getResources().getStringArray(R.array.pp_sections);
    for(int i=0;i<bodies.size();i++){
      boolean open=state.expanded.contains(i);bodies.get(i).setVisibility(open?View.VISIBLE:View.GONE);
      chevrons.get(i).setImageResource(open?R.drawable.ic_expand_more:R.drawable.ic_chevron_right);
      headers.get(i).setContentDescription(getString(open?R.string.bs_collapse:R.string.bs_expand,titles[i]));
      androidx.core.view.ViewCompat.setStateDescription(headers.get(i),getString(open?R.string.bs_section_expanded:R.string.bs_section_collapsed));
    }
    binding.paypalProgress.setVisibility(state.busy?View.VISIBLE:View.INVISIBLE);
    binding.paypalMessage.setText(state.validation.isEmpty()?state.message:state.validation);
    binding.paypalDirty.setVisibility(state.dirty?View.VISIBLE:View.GONE);
    binding.paypalSave.setEnabled(state.canSave);binding.paypalCancel.setEnabled(editable && state.dirty);
    binding.paypalReload.setEnabled(state.authorized && !state.busy);
    back.setEnabled(state.busy || state.dirty); rendering=false;
  }
  private void busyNotice(){Toast.makeText(requireContext(),R.string.bs_busy,Toast.LENGTH_SHORT).show();}
  @Override public boolean confirmNavigation(String destination){
    if(model.current().busy){busyNotice();return true;}
    if(!model.current().dirty)return false;
    confirm("navigate",destination);return true;
  }
  private void confirm(String action,String destination){
    if(getChildFragmentManager().isStateSaved() || getChildFragmentManager().findFragmentByTag("paypal.confirm")!=null)return;
    Bundle args=new Bundle();args.putString("action",action);args.putString("destination",destination);
    args.putBoolean("secretRequired",model.current().secretPresent);
    Confirmation dialog=new Confirmation();dialog.setArguments(args);dialog.show(getChildFragmentManager(),"paypal.confirm");
  }
  private void confirmed(Bundle args){
    if(!model.current().authorized)return;
    String action=args.getString("action");
    if("save".equals(action)){
      if(args.getBoolean("secretRequired") && !model.current().secretPresent)return;
      Editable text=contents.paypalSecret.getText();char[] secret=new char[text.length()];
      TextUtils.getChars(text,0,text.length(),secret,0);model.save(secret);return;
    }
    if("test".equals(action)){model.test();return;}
    model.cancel();
    if("reload".equals(action))model.load();
    if("navigate".equals(action))new ViewModelProvider(requireActivity()).get(MainViewModel.class).selectNavigation(args.getString("destination"));
    if("back".equals(action)){back.setEnabled(false);requireActivity().getOnBackPressedDispatcher().onBackPressed();}
  }
  public static final class Confirmation extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle state){
      String action=requireArguments().getString("action");
      boolean save="save".equals(action),test="test".equals(action);
      return new MaterialAlertDialogBuilder(requireContext())
          .setTitle(save?R.string.pp_confirm_save_title:test?R.string.pp_confirm_test_title:R.string.pp_discard_title)
          .setMessage(save?R.string.pp_confirm_save_message:test?R.string.pp_confirm_test_message:R.string.pp_discard_message)
          .setNegativeButton(R.string.pp_stay,null)
          .setPositiveButton(save||test?R.string.pp_continue:R.string.pp_discard,(d,w)->{
            Fragment parent=getParentFragment();
            if(parent instanceof PayPalSettingsFragment)((PayPalSettingsFragment)parent).confirmed(requireArguments());
          }).create();
    }
  }
  private void clearSecret(){
    if(contents==null || model==null)return;
    model.clearTransientSecret();
    rendering=true;contents.paypalSecret.setText("");rendering=false;
  }
  @Override public void onSaveInstanceState(@NonNull Bundle out){clearSecret();super.onSaveInstanceState(out);}
  @Override public void onStop(){clearSecret();super.onStop();}
  @Override public void onDestroyView(){
    clearSecret();binding=null;contents=null;headers.clear();bodies.clear();chevrons.clear();secretRevision=-1;
    super.onDestroyView();
  }
}
