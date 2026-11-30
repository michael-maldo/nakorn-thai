package dev.techlabs.staffplatform.features.auth;

import android.os.Bundle;
import android.view.*;
import android.view.inputmethod.*;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import dev.techlabs.staffplatform.databinding.FragmentLoginBinding;
import dev.techlabs.staffplatform.identity.ui.AuthViewModel;
import dev.techlabs.staffplatform.identity.data.SessionManager;

public final class LoginFragment extends Fragment {
  private FragmentLoginBinding binding;
  private AuthViewModel auth;
  @Override public View onCreateView(LayoutInflater inflater, ViewGroup parent, Bundle state) {
    binding = FragmentLoginBinding.inflate(inflater, parent, false);
    return binding.getRoot();
  }
  @Override public void onViewCreated(View view, Bundle state) {
    auth = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
    binding.loginButton.setOnClickListener(v -> submit());
    binding.loginPassword.setOnEditorActionListener((v, action, event) -> {
      if (action == EditorInfo.IME_ACTION_DONE) { submit(); return true; }
      return false;
    });
    binding.retrySessionButton.setOnClickListener(v -> auth.retry());
    binding.loginLogoutButton.setOnClickListener(v -> auth.logout());
    auth.state.observe(getViewLifecycleOwner(), value -> {
      binding.loginProgress.setVisibility(value.busy ? View.VISIBLE : View.GONE);
      binding.loginMessage.setText(value.message);
      boolean pending = value.status == SessionManager.Status.LOGOUT_PENDING;
      boolean uncertain = value.status == SessionManager.Status.UNVERIFIED;
      binding.loginButton.setEnabled(!value.busy && !pending && !uncertain);
      binding.loginUsername.setEnabled(!value.busy && !pending && !uncertain);
      binding.loginPassword.setEnabled(!value.busy && !pending && !uncertain);
      binding.retrySessionButton.setVisibility(pending || uncertain ? View.VISIBLE : View.GONE);
      binding.retrySessionButton.setEnabled(!value.busy);
      binding.retrySessionButton.setText(pending
          ? dev.techlabs.staffplatform.R.string.auth_retry_logout : dev.techlabs.staffplatform.R.string.auth_retry);
      binding.loginLogoutButton.setVisibility(uncertain ? View.VISIBLE : View.GONE);
      binding.loginLogoutButton.setEnabled(!value.busy);
      if (value.busy || value.status == SessionManager.Status.AUTHENTICATED)
        binding.loginPassword.getText().clear();
    });
  }
  private void submit() {
    if (binding == null || !binding.loginButton.isEnabled()) return;
    String username = binding.loginUsername.getText().toString();
    String password = binding.loginPassword.getText().toString();
    binding.loginPassword.getText().clear();
    InputMethodManager keyboard = requireContext().getSystemService(InputMethodManager.class);
    if (keyboard != null) keyboard.hideSoftInputFromWindow(binding.getRoot().getWindowToken(), 0);
    auth.login(username, password);
  }
  @Override public void onDestroyView() {
    if (binding != null) binding.loginPassword.getText().clear();
    binding = null; super.onDestroyView();
  }
}
