package dev.techlabs.staffplatform.features.smtpsettings;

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
import com.google.android.material.textfield.TextInputLayout;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.*;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;
import java.util.*;

public final class SmtpSettingsFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentSmtpSettingsBinding binding;private SmtpContentsBinding contents;
  private SmtpSettingsViewModel model;private OnBackPressedCallback back;
  private boolean rendering;private int passwordRevision=-1;
  private final Map<String,TextInputLayout> inputs=new LinkedHashMap<>();
  private final List<View> headers=new ArrayList<>(),bodies=new ArrayList<>();
  private final List<ImageView> chevrons=new ArrayList<>();
  @Override public View onCreateView(@NonNull LayoutInflater inflater,ViewGroup container,Bundle saved){
    binding=FragmentSmtpSettingsBinding.inflate(inflater,container,false);return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view,Bundle saved){
    model=new ViewModelProvider(this,SmtpSettingsViewModel.factory(requireActivity().getApplication())).get(SmtpSettingsViewModel.class);
    contents=SmtpContentsBinding.inflate(getLayoutInflater());
    View[] blocks={contents.smtpServerBlock,contents.smtpCredentialsBlock,contents.smtpDiagnosticsBlock};
    String[] titles=getResources().getStringArray(R.array.smtp_sections),descriptions=getResources().getStringArray(R.array.smtp_descriptions);
    for(int i=0;i<blocks.length;i++){
      View row=getLayoutInflater().inflate(R.layout.item_business_section,binding.smtpSections,false);
      TextView title=row.findViewById(R.id.businessSectionTitle);title.setText(titles[i]);
      androidx.core.view.ViewCompat.setAccessibilityHeading(title,true);
      ((TextView)row.findViewById(R.id.businessSectionDescription)).setText(descriptions[i]);
      View header=row.findViewById(R.id.businessSectionHeader);header.setTag("smtp.section."+i);
      final int section=i;header.setOnClickListener(v->model.toggleSection(section));
      LinearLayout body=row.findViewById(R.id.businessSectionBody);
      ((ViewGroup)blocks[i].getParent()).removeView(blocks[i]);body.addView(blocks[i]);
      headers.add(header);bodies.add(body);chevrons.add(row.findViewById(R.id.businessSectionChevron));
      binding.smtpSections.addView(row);
    }
    inputs.put("host",contents.smtpHostInput);inputs.put("port",contents.smtpPortInput);
    inputs.put("username",contents.smtpUsernameInput);inputs.put("from",contents.smtpFromInput);
    for(Map.Entry<String,TextInputLayout> entry:inputs.entrySet())watch(entry.getValue().getEditText(),entry.getKey());
    contents.smtpPassword.setSaveFromParentEnabled(false);watch(contents.smtpPassword,"password");watch(contents.smtpRecipient,"recipient");
    contents.smtpStarttls.setOnCheckedChangeListener((v,on)->{if(!rendering)model.change("starttls",Boolean.toString(on));});
    contents.smtpReplace.setOnClickListener(v->model.replacePassword());
    contents.smtpClear.setOnCheckedChangeListener((v,on)->{if(!rendering)model.clearExisting(on);});
    binding.smtpSave.setOnClickListener(v->confirm("save",null));
    binding.smtpCancel.setOnClickListener(v->model.cancel());
    binding.smtpReload.setOnClickListener(v->{if(model.current().dirty)confirm("reload",null);else model.load();});
    contents.smtpTest.setOnClickListener(v->confirm("test",null));
    contents.smtpSend.setOnClickListener(v->confirm("email",null));
    back=new OnBackPressedCallback(false){
      public void handleOnBackPressed(){if(model.current().busy){busyNotice();return;}confirm("back",null);}
    };
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),back);
    model.state().observe(getViewLifecycleOwner(),this::render);
  }
  private void watch(EditText edit,String field){
    edit.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence s,int start,int before,int count){
        if(rendering)return;
        if(field.equals("password")){
          char[] buffer=new char[s.length()];TextUtils.getChars(s,0,s.length(),buffer,0);
          boolean present=SmtpSettingsApi.present(buffer),valid=buffer.length<=4096&&!SmtpSettingsApi.masked(buffer);
          Arrays.fill(buffer,'\0');model.passwordEdited(present,valid);
        }else if(field.equals("recipient"))model.recipient(s.toString());
        else model.change(field,s.toString());
      }
    });
  }
  private String source(String value){return getString("DASHBOARD".equals(value)?R.string.smtp_source_dashboard:R.string.smtp_source_environment);}
  private String recorded(String value){return value.isEmpty()?getString(R.string.smtp_never):value;}
  private void render(SmtpSettingsState state){
    if(binding==null)return;rendering=true;
    if(passwordRevision!=state.passwordRevision){contents.smtpPassword.setText("");passwordRevision=state.passwordRevision;}
    boolean editable=state.authorized&&!state.busy&&state.configuration!=null;
    SmtpSettingsApi.Snapshot c=state.configuration;
    for(Map.Entry<String,TextInputLayout> entry:inputs.entrySet()){
      String field=entry.getKey(),value=state.fields.getOrDefault(field,"");
      TextInputLayout input=entry.getValue();
      if(!input.getEditText().getText().toString().equals(value))input.getEditText().setText(value);
      input.setEnabled(editable);input.setError(state.errors.get(field));
      input.setHelperText(c==null?null:getString(R.string.smtp_source,source(c.sources.get(field))));
    }
    contents.smtpStarttls.setEnabled(editable);contents.smtpStarttls.setChecked("true".equals(state.fields.get("starttls")));
    contents.smtpClear.setEnabled(editable);contents.smtpClear.setChecked(state.clearing);
    contents.smtpPasswordInput.setVisibility(c!=null&&(!c.passwordConfigured||state.replacing)&&!state.clearing?View.VISIBLE:View.GONE);
    contents.smtpPasswordInput.setEnabled(editable&&c.encryptionAvailable);contents.smtpPasswordInput.setError(state.errors.get("password"));
    contents.smtpReplace.setVisibility(c!=null&&c.passwordConfigured&&!state.replacing?View.VISIBLE:View.GONE);
    contents.smtpReplace.setEnabled(editable&&c.encryptionAvailable);
    contents.smtpEncryptionNotice.setVisibility(c!=null&&!c.encryptionAvailable?View.VISIBLE:View.GONE);
    contents.smtpRecipientInput.setEnabled(editable);
    if(!contents.smtpRecipient.getText().toString().equals(state.recipient))contents.smtpRecipient.setText(state.recipient);
    contents.smtpRecipientInput.setError(state.recipient.isEmpty()?null:state.recipientError.isEmpty()?null:state.recipientError);
    contents.smtpTest.setEnabled(state.canTest);contents.smtpSend.setEnabled(state.canSendEmail);
    contents.smtpDiagnosticDraftNotice.setVisibility(state.dirty?View.VISIBLE:View.GONE);
    if(c!=null){
      contents.smtpStatus.setText(getString(R.string.smtp_status,c.state.replace('_',' '),getString(c.enabled?R.string.smtp_enabled:R.string.smtp_disabled),
          c.validation.replace('_',' '),recorded(c.testedAt),recorded(c.updatedAt),recorded(c.updatedBy)));
      contents.smtpPasswordStatus.setText(getString(R.string.smtp_password_status,getString(c.passwordConfigured?R.string.smtp_configured:R.string.smtp_not_configured),source(c.sources.get("password"))));
      contents.smtpTlsSource.setText(getString(R.string.smtp_source,source(c.sources.get("starttls"))));
    }else{contents.smtpStatus.setText("");contents.smtpPasswordStatus.setText("");contents.smtpTlsSource.setText("");}
    String[] titles=getResources().getStringArray(R.array.smtp_sections);
    for(int i=0;i<bodies.size();i++){
      boolean open=state.expanded.contains(i);bodies.get(i).setVisibility(open?View.VISIBLE:View.GONE);
      chevrons.get(i).setImageResource(open?R.drawable.ic_expand_more:R.drawable.ic_chevron_right);
      headers.get(i).setContentDescription(getString(open?R.string.bs_collapse:R.string.bs_expand,titles[i]));
      androidx.core.view.ViewCompat.setStateDescription(headers.get(i),getString(open?R.string.bs_section_expanded:R.string.bs_section_collapsed));
    }
    int activity=state.activity.equals("load")?R.string.smtp_loading:state.activity.equals("save")?R.string.smtp_saving
        :state.activity.equals("email")?R.string.smtp_sending:R.string.smtp_testing;
    binding.smtpMessage.setText(state.busy?getString(activity):state.message);
    binding.smtpProgress.setVisibility(state.busy?View.VISIBLE:View.INVISIBLE);
    binding.smtpDirty.setVisibility(state.dirty?View.VISIBLE:View.GONE);
    binding.smtpSave.setEnabled(state.canSave);binding.smtpCancel.setEnabled(editable&&state.dirty);
    binding.smtpReload.setEnabled(state.authorized&&!state.busy);back.setEnabled(state.busy||state.dirty);rendering=false;
  }
  private void busyNotice(){Toast.makeText(requireContext(),R.string.bs_busy,Toast.LENGTH_SHORT).show();}
  @Override public boolean confirmNavigation(String destination){
    if(model.current().busy){busyNotice();return true;}if(!model.current().dirty)return false;
    confirm("navigate",destination);return true;
  }
  private void confirm(String action,String destination){
    if(getChildFragmentManager().isStateSaved()||getChildFragmentManager().findFragmentByTag("smtp.confirm")!=null)return;
    Bundle args=new Bundle();args.putString("action",action);args.putString("destination",destination);
    args.putBoolean("passwordRequired",model.current().passwordPresent);
    if(action.equals("email"))args.putString("recipient",model.current().recipient.trim());
    Confirmation dialog=new Confirmation();dialog.setArguments(args);dialog.show(getChildFragmentManager(),"smtp.confirm");
  }
  private void confirmed(Bundle args){
    if(!model.current().authorized)return;String action=args.getString("action");
    if(action.equals("save")){
      if(args.getBoolean("passwordRequired")&&!model.current().passwordPresent)return;
      Editable text=contents.smtpPassword.getText();char[] buffer=new char[text.length()];
      TextUtils.getChars(text,0,text.length(),buffer,0);model.save(buffer);return;
    }
    if(action.equals("test")){model.testConnection();return;}
    if(action.equals("email")){model.sendTestEmail(args.getString("recipient"));return;}
    model.cancel();if(action.equals("reload"))model.load();
    if(action.equals("navigate"))new ViewModelProvider(requireActivity()).get(MainViewModel.class).selectNavigation(args.getString("destination"));
    if(action.equals("back")){back.setEnabled(false);requireActivity().getOnBackPressedDispatcher().onBackPressed();}
  }
  public static final class Confirmation extends DialogFragment{
    @NonNull @Override public Dialog onCreateDialog(Bundle saved){
      String action=requireArguments().getString("action");boolean save=action.equals("save"),test=action.equals("test"),email=action.equals("email");
      int title=save?R.string.smtp_confirm_save_title:test?R.string.smtp_confirm_test_title:email?R.string.smtp_confirm_email_title:R.string.smtp_discard_title;
      String text=email?getString(R.string.smtp_confirm_email_message,requireArguments().getString("recipient"))
          :getString(save?R.string.smtp_confirm_save_message:test?R.string.smtp_confirm_test_message:R.string.smtp_discard_message);
      return new MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(text)
          .setNegativeButton(R.string.smtp_stay,null).setPositiveButton(save||test||email?R.string.smtp_continue:R.string.smtp_discard,(d,w)->{
            if(getParentFragment() instanceof SmtpSettingsFragment)((SmtpSettingsFragment)getParentFragment()).confirmed(requireArguments());
          }).create();
    }
  }
  private void clearPassword(){
    if(contents==null||model==null)return;model.clearTransientPassword();
    rendering=true;contents.smtpPassword.setText("");rendering=false;
  }
  @Override public void onSaveInstanceState(@NonNull Bundle out){clearPassword();super.onSaveInstanceState(out);}
  @Override public void onStop(){clearPassword();super.onStop();}
  @Override public void onDestroyView(){
    clearPassword();binding=null;contents=null;inputs.clear();headers.clear();bodies.clear();chevrons.clear();passwordRevision=-1;
    super.onDestroyView();
  }
}
