package dev.techlabs.staffplatform.features.staffadmin;

import android.app.Dialog;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.fragment.app.*;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.FragmentStaffAdminBinding;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;

public final class StaffAdminFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentStaffAdminBinding binding;private StaffAdminViewModel model;private StaffAccountAdapter adapter;
  private OnBackPressedCallback back;private boolean rendering;private String shownEditor="";
  @Override public View onCreateView(@NonNull LayoutInflater inflater,ViewGroup parent,Bundle state){
    binding=FragmentStaffAdminBinding.inflate(inflater,parent,false);return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view,Bundle saved){
    model=new ViewModelProvider(this,StaffAdminViewModel.factory(requireActivity().getApplication())).get(StaffAdminViewModel.class);
    adapter=new StaffAccountAdapter(account->{if(model.current().dirty)confirm("edit",account.id);else{clearPassword(false);model.edit(account);}});
    binding.staffList.setLayoutManager(new LinearLayoutManager(requireContext()));binding.staffList.setAdapter(adapter);
    binding.staffRole.setAdapter(new ArrayAdapter<>(requireContext(),android.R.layout.simple_spinner_dropdown_item,getResources().getStringArray(R.array.sa_role_labels)));
    binding.staffName.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int n){}public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence s,int a,int before,int count){if(!rendering)model.name(s.toString());}
    });
    binding.staffPassword.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int n){}public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence s,int a,int before,int count){if(!rendering)model.passwordEntered(s.length()>0);}
    });
    binding.staffRole.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
      public void onNothingSelected(android.widget.AdapterView<?> parent){}
      public void onItemSelected(android.widget.AdapterView<?> parent,View selected,int position,long id){
        if(!rendering&&model.current().editing&&position<StaffAdminApi.ROLES.size())model.role(StaffAdminApi.ROLES.get(position));
      }
    });
    binding.staffEnabled.setOnCheckedChangeListener((button,checked)->{if(!rendering)model.enabled(checked);});
    binding.staffAdd.setOnClickListener(v->{if(model.current().dirty)confirm("add",null);else{clearPassword(false);model.add();}});
    binding.staffReload.setOnClickListener(v->{if(model.current().dirty)confirm("reload",null);else{clearPassword(false);model.load();}});
    binding.staffSave.setOnClickListener(v->{
      StaffAdminState s=model.current();
      if(s.original!=null&&s.original.enabled&&!s.enabled)confirm("disable",null);else save();
    });
    binding.staffCancel.setOnClickListener(v->{clearPassword(false);model.cancel();});
    back=new OnBackPressedCallback(false){@Override public void handleOnBackPressed(){
      if(busy()){Toast.makeText(requireContext(),R.string.sa_busy,Toast.LENGTH_SHORT).show();return;}
      if(model.current().dirty)confirm("back",null);else{clearPassword(false);model.cancel();}
    }};
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),back);
    model.state().observe(getViewLifecycleOwner(),this::render);
  }
  private boolean busy(){return model.current().loading||model.current().saving;}
  private void save(){
    Editable text=binding.staffPassword.getText();char[] secret=new char[text==null?0:text.length()];
    if(text!=null)text.getChars(0,text.length(),secret,0);
    if(model.save(secret))clearPassword(false);
  }
  private void render(StaffAdminState s){
    if(binding==null)return;rendering=true;
    binding.staffProgress.setVisibility(s.loading||s.saving?View.VISIBLE:View.INVISIBLE);
    binding.staffMessage.setText(s.loading&&s.accounts==null?getString(R.string.sa_loading):s.message);
    binding.staffAdd.setEnabled(s.editable());binding.staffReload.setEnabled(s.authorized&&!s.loading&&!s.saving);
    binding.staffEditor.setVisibility(s.authorized&&s.editing?View.VISIBLE:View.GONE);
    binding.staffEmpty.setVisibility(s.authorized&&s.accounts!=null&&s.accounts.isEmpty()?View.VISIBLE:View.GONE);
    adapter.update(s.authorized?s.accounts:null,s.editable());
    String editor=s.editing?(s.creating?"new":s.original.id):"";
    if(!shownEditor.equals(editor)){binding.staffPassword.setText("");shownEditor=editor;}
    binding.staffEditorTitle.setText(s.creating?R.string.sa_new:R.string.sa_edit);
    if(!binding.staffName.getText().toString().equals(s.username))binding.staffName.setText(s.username);
    binding.staffName.setEnabled(s.editable()&&s.creating);
    binding.staffRole.setEnabled(s.editable());int index=StaffAdminApi.ROLES.indexOf(s.role);if(index>=0&&binding.staffRole.getSelectedItemPosition()!=index)binding.staffRole.setSelection(index);
    binding.staffEnabled.setVisibility(s.creating?View.GONE:View.VISIBLE);binding.staffEnabled.setEnabled(s.editable());binding.staffEnabled.setChecked(s.enabled);
    binding.staffPasswordLayout.setHint(s.creating?R.string.sa_password:R.string.sa_new_password);
    binding.staffPassword.setEnabled(s.editable());
    binding.staffSave.setEnabled(s.editable()&&s.editing);binding.staffCancel.setEnabled(s.authorized&&!s.loading&&!s.saving&&s.editing);
    back.setEnabled(s.editing||s.loading||s.saving);rendering=false;
  }
  private void clearPassword(boolean explain){
    if(binding==null)return;
    if(explain&&model!=null)model.passwordCleared();
    rendering=true;binding.staffPassword.setText("");rendering=false;
  }
  @Override public boolean confirmNavigation(String destination){
    if(busy()){Toast.makeText(requireContext(),R.string.sa_busy,Toast.LENGTH_SHORT).show();return true;}
    if(!model.current().dirty)return false;confirm("navigate",destination);return true;
  }
  private void confirm(String action,String target){
    if(getChildFragmentManager().isStateSaved()||getChildFragmentManager().findFragmentByTag("staff.confirm")!=null)return;
    Bundle args=new Bundle();args.putString("action",action);args.putString("target",target);
    args.putBoolean("hadPassword",model.current().passwordEntered);
    Confirmation dialog=new Confirmation();dialog.setArguments(args);dialog.show(getChildFragmentManager(),"staff.confirm");
  }
  private void confirmed(String action,String target,boolean hadPassword){
    if(binding==null||!model.current().authorized)return;
    if(action.equals("disable")){
      if(hadPassword&&!model.current().passwordEntered){
        Toast.makeText(requireContext(),R.string.sa_password_cleared,Toast.LENGTH_LONG).show();return;
      }
      save();return;
    }
    clearPassword(false);model.cancel();
    if(action.equals("reload"))model.load();
    if(action.equals("add"))model.add();
    if(action.equals("edit")&&model.current().accounts!=null)
      for(StaffAdminApi.Account account:model.current().accounts)if(account.id.equals(target)){model.edit(account);break;}
    if(action.equals("navigate"))new ViewModelProvider(requireActivity()).get(MainViewModel.class).selectNavigation(target);
    if(action.equals("back")){back.setEnabled(false);requireActivity().getOnBackPressedDispatcher().onBackPressed();}
  }
  public static final class Confirmation extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle state){
      boolean disable="disable".equals(requireArguments().getString("action"));
      return new MaterialAlertDialogBuilder(requireContext()).setTitle(disable?R.string.sa_disable_title:R.string.bs_discard_title)
          .setMessage(disable?R.string.sa_disable_message:R.string.bs_discard_message)
          .setNegativeButton(R.string.bs_stay,null).setPositiveButton(disable?R.string.sa_disable_confirm:R.string.bs_discard,(dialog,which)->{
            Fragment parent=getParentFragment();if(parent instanceof StaffAdminFragment)
              ((StaffAdminFragment)parent).confirmed(requireArguments().getString("action"),requireArguments().getString("target"),requireArguments().getBoolean("hadPassword"));
          }).create();
    }
  }
  @Override public void onStop(){clearPassword(true);super.onStop();}
  @Override public void onDestroyView(){clearPassword(false);binding=null;adapter=null;super.onDestroyView();}
}
