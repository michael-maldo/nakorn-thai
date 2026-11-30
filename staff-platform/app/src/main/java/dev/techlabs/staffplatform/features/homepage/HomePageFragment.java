package dev.techlabs.staffplatform.features.homepage;

import android.app.Dialog;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.fragment.app.*;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import dev.techlabs.staffplatform.*;
import dev.techlabs.staffplatform.databinding.FragmentHomePageBinding;
import dev.techlabs.staffplatform.navigation.UnsavedNavigationGuard;
import java.util.Locale;

public final class HomePageFragment extends Fragment implements UnsavedNavigationGuard {
  private FragmentHomePageBinding binding;
  private HomePageViewModel model;
  private OnBackPressedCallback back;
  @Override public View onCreateView(@NonNull LayoutInflater inflater,ViewGroup container,Bundle saved){
    binding=FragmentHomePageBinding.inflate(inflater,container,false);return binding.getRoot();
  }
  @Override public void onViewCreated(@NonNull View view,Bundle saved){
    model=new ViewModelProvider(this,HomePageViewModel.factory(requireActivity().getApplication())).get(HomePageViewModel.class);
    binding.homeRefresh.setOnClickListener(v->{if(model.current().dirty)confirm("reload",null);else model.load();});
    binding.homeSave.setOnClickListener(v->model.save());
    binding.homeCancel.setOnClickListener(v->model.cancel());
    binding.homeView.setOnClickListener(v->model.openWebsite());
    binding.homeActions.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
      if(binding==null)return;
      int orientation=right-left>=dp(650)?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL;
      if(binding.homeActions.getOrientation()!=orientation)binding.homeActions.setOrientation(orientation);
    });
    back=new OnBackPressedCallback(false){
      @Override public void handleOnBackPressed(){
        if(busy(model.current())){Toast.makeText(requireContext(),R.string.hp_busy,Toast.LENGTH_SHORT).show();return;}
        confirm("back",null);
      }
    };
    requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),back);
    model.state().observe(getViewLifecycleOwner(),this::render);
  }
  private boolean busy(HomePageState state){return state.loading||state.saving||state.opening;}
  private void render(HomePageState state){
    if(binding==null)return;
    binding.homeProgress.setVisibility(busy(state)?View.VISIBLE:View.INVISIBLE);
    binding.homeMessage.setText(state.loading&&state.baseline==null?getString(R.string.hp_loading):state.message);
    binding.homePanel.setVisibility(state.authorized&&state.baseline!=null?View.VISIBLE:View.GONE);
    binding.homeRefresh.setEnabled(state.authorized&&!busy(state));
    binding.homeSave.setEnabled(state.canSave());binding.homeSave.setText(state.saving?R.string.hp_saving:R.string.hp_save);
    binding.homeCancel.setEnabled(state.authorized&&state.baseline!=null&&!busy(state)&&state.dirty);
    binding.homeView.setEnabled(state.editable());
    binding.homeLimit.setVisibility(state.selected.size()>=20?View.VISIBLE:View.GONE);
    back.setEnabled(state.dirty||busy(state));
    binding.homeChoices.removeAllViews();binding.homeOrder.removeAllViews();
    if(state.baseline!=null&&state.authorized){
      if(state.baseline.choices.isEmpty())label(binding.homeChoices,getString(R.string.hp_no_collections));
      for(HomePageApi.Choice choice:state.baseline.choices){
        MaterialCheckBox check=new MaterialCheckBox(binding.homeChoices.getContext());
        String title="PUBLISHED".equals(choice.status)?choice.name:
            getString(R.string.hp_hidden,choice.name,choice.status.toLowerCase(Locale.ROOT));
        check.setText(title);check.setTag("home.choice."+choice.id);check.setSaveEnabled(false);
        boolean selected=state.selected.contains(choice.id);check.setChecked(selected);
        check.setEnabled(state.editable()&&(selected||state.selected.size()<20));
        binding.homeChoices.addView(check,new LinearLayout.LayoutParams(-1,-2));
        check.setOnCheckedChangeListener((button,checked)->model.select(choice.id,checked));
      }
      if(state.selected.isEmpty())label(binding.homeOrder,getString(R.string.hp_empty));
      for(int i=0;i<state.selected.size();i++){
        final int index=i;String id=state.selected.get(i),name=getString(R.string.hp_missing);
        for(HomePageApi.Choice choice:state.baseline.choices)if(choice.id.equals(id)){name=choice.name;break;}
        LinearLayout row=new LinearLayout(binding.homeOrder.getContext());row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0,dp(8),0,dp(8));row.setTag("home.row."+id);
        label(row,getString(R.string.hp_position,i+1,name));
        LinearLayout actions=new LinearLayout(row.getContext());actions.setOrientation(LinearLayout.HORIZONTAL);row.addView(actions);
        MaterialButton up=new MaterialButton(actions.getContext());up.setText(R.string.hp_up);up.setTag("home.up."+id);
        up.setContentDescription(getString(R.string.hp_move_up,name));up.setEnabled(state.editable()&&i>0);
        MaterialButton down=new MaterialButton(actions.getContext());down.setText(R.string.hp_down);down.setTag("home.down."+id);
        down.setContentDescription(getString(R.string.hp_move_down,name));down.setEnabled(state.editable()&&i<state.selected.size()-1);
        actions.addView(up,new LinearLayout.LayoutParams(0,-2,1));actions.addView(down,new LinearLayout.LayoutParams(0,-2,1));
        up.setOnClickListener(v->model.move(index,-1));down.setOnClickListener(v->model.move(index,1));
        binding.homeOrder.addView(row);
      }
    }
    if(state.website!=null){
      String url=state.website;model.websiteHandled();
      try{Intent intent=new Intent(Intent.ACTION_VIEW,Uri.parse(url));intent.addCategory(Intent.CATEGORY_BROWSABLE);startActivity(intent);}
      catch(ActivityNotFoundException failure){Toast.makeText(requireContext(),R.string.hp_browser_error,Toast.LENGTH_LONG).show();}
    }
  }
  private void label(LinearLayout parent,String value){
    TextView text=new TextView(parent.getContext());text.setText(value);text.setPadding(0,dp(6),0,dp(6));parent.addView(text);
  }
  private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
  @Override public boolean confirmNavigation(String destination){
    HomePageState state=model.current();
    if(busy(state)){Toast.makeText(requireContext(),R.string.hp_busy,Toast.LENGTH_SHORT).show();return true;}
    if(!state.dirty)return false;confirm("navigate",destination);return true;
  }
  private void confirm(String action,String destination){
    if(getChildFragmentManager().isStateSaved()||getChildFragmentManager().findFragmentByTag("home.confirm")!=null)return;
    Bundle args=new Bundle();args.putString("action",action);args.putString("destination",destination);
    Confirmation dialog=new Confirmation();dialog.setArguments(args);dialog.show(getChildFragmentManager(),"home.confirm");
  }
  private void confirmed(String action,String destination){
    if(!model.current().authorized)return;model.cancel();
    if("reload".equals(action))model.load();
    if("navigate".equals(action))new ViewModelProvider(requireActivity()).get(MainViewModel.class).selectNavigation(destination);
    if("back".equals(action)){back.setEnabled(false);requireActivity().getOnBackPressedDispatcher().onBackPressed();}
  }
  public static final class Confirmation extends DialogFragment {
    @NonNull @Override public Dialog onCreateDialog(Bundle saved){
      return new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.bs_discard_title)
          .setMessage(R.string.bs_discard_message).setNegativeButton(R.string.bs_stay,null)
          .setPositiveButton(R.string.bs_discard,(dialog,which)->{
            Fragment parent=getParentFragment();
            if(parent instanceof HomePageFragment)((HomePageFragment)parent).confirmed(
                requireArguments().getString("action"),requireArguments().getString("destination"));
          }).create();
    }
  }
  @Override public void onDestroyView(){binding=null;super.onDestroyView();}
}
