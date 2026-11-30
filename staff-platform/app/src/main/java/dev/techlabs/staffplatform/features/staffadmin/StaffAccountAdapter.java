package dev.techlabs.staffplatform.features.staffadmin;

import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import dev.techlabs.staffplatform.R;
import java.util.*;
import java.util.function.Consumer;

final class StaffAccountAdapter extends RecyclerView.Adapter<StaffAccountAdapter.Holder> {
  private List<StaffAdminApi.Account> accounts=Collections.emptyList();private boolean enabled;
  private final Consumer<StaffAdminApi.Account> click;
  StaffAccountAdapter(Consumer<StaffAdminApi.Account> click){this.click=click;}
  void update(List<StaffAdminApi.Account> value,boolean enabled){accounts=value==null?Collections.emptyList():value;this.enabled=enabled;notifyDataSetChanged();}
  @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent,int type){
    return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_staff_account,parent,false));
  }
  @Override public void onBindViewHolder(@NonNull Holder holder,int position){
    StaffAdminApi.Account account=accounts.get(position);holder.name.setText(account.username);
    holder.status.setText(holder.itemView.getContext().getString(R.string.sa_row_role_status,account.role,
        holder.itemView.getContext().getString(account.enabled?R.string.sa_status_enabled:R.string.sa_status_disabled)));
    holder.edit.setEnabled(enabled);holder.edit.setTag("staff.edit."+account.id);
    holder.edit.setContentDescription(holder.itemView.getContext().getString(R.string.sa_edit_description,account.username));
    holder.edit.setOnClickListener(v->click.accept(account));
  }
  @Override public int getItemCount(){return accounts.size();}
  static final class Holder extends RecyclerView.ViewHolder {
    final TextView name,status;final View edit;
    Holder(View view){super(view);name=view.findViewById(R.id.staffRowName);status=view.findViewById(R.id.staffRowStatus);edit=view.findViewById(R.id.staffRowEdit);}
  }
}
