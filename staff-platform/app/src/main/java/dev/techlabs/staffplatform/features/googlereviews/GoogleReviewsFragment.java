package dev.techlabs.staffplatform.features.googlereviews;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.techlabs.staffplatform.R;
import dev.techlabs.staffplatform.databinding.FragmentGoogleReviewsBinding;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Arrays;
import static dev.techlabs.staffplatform.features.googlereviews.GoogleReviewsViewModel.*;

public final class GoogleReviewsFragment extends Fragment {
    private static final String[] PUBLICATION = {"All", "Featured", "Not featured"};
    private static final String[] RATINGS = {"All ratings", "1 star", "2 stars", "3 stars", "4 stars", "5 stars"};
    private static final String[] SORT = {"Newest first", "Oldest first", "Highest rating", "Lowest rating"};
    private FragmentGoogleReviewsBinding binding;
    private GoogleReviewsViewModel model;
    private final TextView[] stats = new TextView[3];
    private LinearLayout list, detail, controls;
    private ScrollView listScroll, detailScroll;
    private TextInputEditText search;
    private AlertDialog reviewDialog;
    private int renderedTab = -2;
    private boolean split, rendering;
    private int availableWidth;
    private String detailId = "";
    private boolean editEnabled;
    private int editMaximum, editOrdering;
    private JsonObject settingsBaseline;
    private int previousReviewCount, previousPage;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle saved) {
        binding = FragmentGoogleReviewsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override public void onViewCreated(@NonNull View view, Bundle saved) {
        model = new ViewModelProvider(this).get(GoogleReviewsViewModel.class);
        if (saved != null && model.tab < 0) model.tab = saved.getInt("googleReviewsTab", -1);
        String[] titles = {"Total Reviews", "Overall Rating", "Featured Reviews"};
        for (int i = 0; i < titles.length; i++) {
            MaterialCardView card = card();
            LinearLayout content = column();
            content.setPadding(dp(8), dp(6), dp(8), dp(6));
            stats[i] = styledText("—", com.google.android.material.R.attr.textAppearanceTitleLarge);
            content.addView(stats[i]);
            content.addView(styledText(titles[i], com.google.android.material.R.attr.textAppearanceLabelMedium));
            card.addView(content);
            LinearLayout.LayoutParams sizing = new LinearLayout.LayoutParams(0, -1, 1);
            if (i != 0) sizing.leftMargin = dp(8);
            binding.grStatistics.addView(card, sizing);
        }
        for (String title : new String[]{"Reviews", "Google Connection", "Website Display"})
            binding.grTabs.addTab(binding.grTabs.newTab().setText(title), false);
        binding.grTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                if (!rendering) model.setTab(tab.getPosition());
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });
        binding.grManageConnection.setOnClickListener(v -> model.setTab(1));
        binding.grSync.setOnClickListener(v -> model.sync());
        view.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int width = r - l;
            if (width == availableWidth) return;
            availableWidth = width;
            boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                    && r - l >= dp(660);
            if (wide != split) {
                split = wide;
                renderedTab = -2;
            }
            render();
        });
        model.changes.observe(getViewLifecycleOwner(), value -> render());
    }

    @Override public void onResume() { super.onResume(); model.resume(); }
    @Override public void onPause() { model.pause(); super.onPause(); }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        if (model != null) state.putInt("googleReviewsTab", model.tab);
    }

    private void render() {
        if (binding == null) return;
        rendering = true;
        try {
            renderHeader();
            binding.grTabs.setVisibility(model.allowed() ? View.VISIBLE : View.GONE);
            int tab = model.allowed() ? (model.tab < 0 ? 1 : model.tab) : -1;
            if (tab >= 0 && binding.grTabs.getSelectedTabPosition() != tab)
                binding.grTabs.selectTab(binding.grTabs.getTabAt(tab));
            if (tab != renderedTab) {
                binding.grWorkspace.removeAllViews();
                dismissDetails();
                renderedTab = tab;
                if (tab == 0) buildReviews();
                else {
                    detailScroll = new ScrollView(requireContext());
                    controls = column();
                    controls.setPadding(0, dimension(R.dimen.gr_gap), 0, dimension(R.dimen.gr_gap));
                    detailScroll.addView(controls);
                    binding.grWorkspace.addView(detailScroll);
                }
            }
            switch (tab) {
                case 0: renderReviews(); break;
                case 1: renderConnection(); break;
                case 2: renderWebsite(); break;
                default:
                    controls.removeAllViews();
                    controls.addView(body(model.allowed() ? "Loading Google Reviews…" : "An administrator session is required."));
            }
            if (model.authorizationUrl != null) {
                String url = model.authorizationUrl;
                model.authorizationUrl = null;
                Uri uri = Uri.parse(url);
                if ("https".equals(uri.getScheme()) && "accounts.google.com".equals(uri.getHost())
                        && "/o/oauth2/v2/auth".equals(uri.getPath()) && uri.getUserInfo() == null) open(uri);
            }
        } finally {
            rendering = false;
        }
    }

    private void renderHeader() {
        String state = model.connection();
        boolean hasLocation = !text(model.status, "location").isEmpty();
        boolean showSummary = hasLocation && model.connectable();
        binding.grSummary.setVisibility(showSummary ? View.VISIBLE : View.GONE);
        binding.grStatistics.setVisibility(showSummary && availableWidth >= dp(240) ? View.VISIBLE : View.GONE);
        binding.grSubtitle.setVisibility(showSummary && availableWidth >= dp(400) ? View.VISIBLE : View.GONE);
        boolean wide = availableWidth >= dp(600);
        binding.grSummaryRow.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        binding.grStatus.setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0));
        binding.grSummaryActions.setLayoutParams(new LinearLayout.LayoutParams(wide ? dp(286) : -1, -2));
        boolean stackActions = availableWidth < dp(240);
        binding.grSummaryActions.setOrientation(stackActions ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        binding.grSync.setLayoutParams(new LinearLayout.LayoutParams(stackActions ? -1 : 0, -2, stackActions ? 0 : 1));
        LinearLayout.LayoutParams manage = new LinearLayout.LayoutParams(stackActions ? -1 : 0, -2, stackActions ? 0 : 1);
        if (!stackActions) manage.setMarginStart(dp(8));
        binding.grManageConnection.setLayoutParams(manage);
        String label = connectionLabel();
        String name = text(model.status, "businessName"), address = text(model.status, "locationAddress");
        String sync = text(model.status, "lastSuccess");
        String heading = name.isEmpty() ? "Google Business Profile" : name;
        binding.grStatus.setText(heading + (address.isEmpty() ? "" : "\n" + address) + "\n" + label + " · "
                + (sync.isEmpty() ? getString(R.string.gr_never_synced) : getString(R.string.gr_last_synced, date(sync, true))));
        binding.grSync.setEnabled(model.connectable() && !model.busy && !state.equals("SYNCING") && !state.equals("EXPIRED"));
        stats[0].setText(value("totalReviews"));
        stats[1].setText(value("rating"));
        stats[2].setText(model.status == null ? "—" : Integer.toString(model.featured));
        String message = model.error != null ? model.error : model.notice;
        if (message == null && model.tab != 1 && !model.connectable()) {
            int explanation = diagnosticExplanation();
            if (explanation != 0) message = getString(explanation);
        }
        if (message == null && model.tab == 0 && state.equals("ERROR") && !text(model.status, "error").isEmpty())
            message = text(model.status, "error");
        binding.grMessage.setVisibility(message == null ? View.GONE : View.VISIBLE);
        binding.grMessage.setText(message);
    }

    private String connectionLabel() {
        if (model.diagnostics.needsSetup()) return getString(R.string.gr_setup_required);
        switch (model.diagnostics) {
            case CHECKING: return getString(R.string.gr_checking);
            case SIGN_IN_REQUIRED: return "Authorization required";
            case ROUTE_UNAUTHORIZED: return getString(R.string.gr_backend_unavailable);
            case ACCESS_DENIED: return "Access denied";
            case READY: break;
            default: return getString(R.string.gr_backend_unavailable);
        }
        String label;
        String state = model.connection();
        switch (state) {
            case "CONNECTED": label = "Connected"; break;
            case "AUTHORIZATION_REQUIRED": label = "Authorization required"; break;
            case "AUTHORIZATION_RECEIVED": label = "Authorization received"; break;
            case "LOCATION_REQUIRED": label = "Select a location"; break;
            case "SYNCING": label = "Syncing…"; break;
            case "EXPIRED": label = "Connection expired"; break;
            case "ERROR": label = "Error"; break;
            case "DISCONNECTED": label = "Not connected"; break;
            default: label = model.allowed() ? "Loading…" : "Access unavailable";
        }
        return label;
    }

    private int diagnosticExplanation() {
        switch (model.diagnostics) {
            case MISSING_OAUTH_SETTINGS: return R.string.gr_diag_missing;
            case INVALID_OAUTH_SETTINGS: return R.string.gr_diag_invalid_oauth;
            case INVALID_REDIRECT_URI: return R.string.gr_diag_redirect;
            case CREDENTIAL_STORAGE_UNAVAILABLE: return R.string.gr_diag_storage;
            case DISABLED: return R.string.gr_diag_disabled;
            case SETUP_REQUIRED: return R.string.gr_diag_legacy;
            case ENDPOINT_UNAVAILABLE: return R.string.gr_diag_endpoint;
            case NETWORK_UNAVAILABLE: return R.string.gr_diag_network;
            case BACKEND_UNAVAILABLE: return R.string.gr_diag_server;
            case SIGN_IN_REQUIRED: return R.string.gr_diag_sign_in;
            case ROUTE_UNAUTHORIZED: return R.string.gr_diag_route_unauthorized;
            case ACCESS_DENIED: return R.string.gr_diag_access_denied;
            default: return 0;
        }
    }

    private String value(String key) {
        String value = text(model.status, key);
        return value.isEmpty() ? "—" : value;
    }

    private void buildReviews() {
        LinearLayout workspace = new LinearLayout(requireContext());
        workspace.setOrientation(split ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        binding.grWorkspace.addView(workspace, new ViewGroup.LayoutParams(-1, -1));
        listScroll = new ScrollView(requireContext());
        listScroll.setFillViewport(true);
        LinearLayout left = column();
        left.setPadding(0, dimension(R.dimen.gr_gap), 0, dimension(R.dimen.gr_gap));
        listScroll.addView(left);
        LinearLayout.LayoutParams leftSize = new LinearLayout.LayoutParams(split ? 0 : -1, -1, split ? 42 : 0);
        workspace.addView(listScroll, leftSize);
        TextInputLayout box = new TextInputLayout(requireContext(), null,
                com.google.android.material.R.attr.textInputOutlinedStyle);
        box.setHint(R.string.gr_search);
        box.setEndIconMode(TextInputLayout.END_ICON_CLEAR_TEXT);
        search = new TextInputEditText(box.getContext());
        search.setSingleLine();
        search.setMaxLines(1);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(200)});
        search.setText(model.query);
        box.addView(search, new LinearLayout.LayoutParams(-1, -2));
        left.addView(box);
        MaterialButton filters = button("Filters and sort", this::showFilters);
        left.addView(filters);
        list = column();
        left.addView(list);
        if (split) {
            detailScroll = new ScrollView(requireContext());
            detail = column();
            detail.setPadding(0, dimension(R.dimen.gr_gap), 0, dimension(R.dimen.gr_gap));
            detailScroll.addView(detail);
            LinearLayout.LayoutParams detailSize = new LinearLayout.LayoutParams(0, -1, 58);
            detailSize.leftMargin = dimension(R.dimen.gr_pane_gap);
            workspace.addView(detailScroll, detailSize);
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!rendering) model.setSearch(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        previousReviewCount = 0;
    }

    private void showFilters() {
        LinearLayout form = column();
        form.setPadding(dimension(R.dimen.gr_page_padding), dp(8), dimension(R.dimen.gr_page_padding), 0);
        Spinner publication = spinner(form, "Publication", PUBLICATION, model.publication);
        Spinner stars = spinner(form, "Star rating", RATINGS, model.stars);
        Spinner sort = spinner(form, "Sort", SORT, model.sort);
        new MaterialAlertDialogBuilder(requireContext()).setTitle("Filters and sort").setView(form)
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Clear Filters", (dialog, which) -> {
                    search.setText("");
                    model.filters(0, 0, 0);
                })
                .setPositiveButton("Apply", (dialog, which) ->
                        model.filters(publication.getSelectedItemPosition(), stars.getSelectedItemPosition(),
                                sort.getSelectedItemPosition())).show();
    }

    private void renderReviews() {
        if (!search.getText().toString().equals(model.query)) search.setText(model.query);
        int scroll = model.page == previousPage && model.reviews.size() >= previousReviewCount ? listScroll.getScrollY() : 0;
        previousPage = model.page;
        previousReviewCount = model.reviews.size();
        list.removeAllViews();
        if (model.publication != 0 || model.stars != 0 || model.sort != 0)
            list.addView(body(PUBLICATION[model.publication] + " · " + RATINGS[model.stars] + " · " + SORT[model.sort]));
        if (model.reviews.isEmpty()) {
            if (model.loadingReviews) list.addView(body("Loading reviews…"));
            else if (text(model.status, "location").isEmpty())
                list.addView(button("Connect Google Business Profile", () -> model.setTab(1)));
            else list.addView(body("No reviews match the current filters."));
        }
        for (JsonObject review : model.reviews) list.addView(reviewCard(review, false));
        if (model.page > 0 || model.hasMore) {
            LinearLayout pagination = new LinearLayout(requireContext());
            if (model.page > 0) {
                MaterialButton previous = button("Previous page", () -> model.loadReviews(model.page - 1));
                previous.setEnabled(!model.loadingReviews);
                pagination.addView(previous, new LinearLayout.LayoutParams(0, -2, 1));
            }
            if (model.hasMore) {
                MaterialButton next = button("Next page", () -> model.loadReviews(model.page + 1));
                next.setEnabled(!model.loadingReviews);
                pagination.addView(next, new LinearLayout.LayoutParams(0, -2, 1));
            }
            list.addView(pagination);
        }
        ScrollView currentScroll = listScroll;
        currentScroll.post(() -> currentScroll.scrollTo(0, scroll));
        if (split) {
            detail.removeAllViews();
            if (model.selected == null) detail.addView(body("Select a review to see its details."));
            else detail.addView(details(model.selected));
            String next = text(model.selected, "id");
            if (!next.equals(detailId)) detailScroll.scrollTo(0, 0);
            detailId = next;
        } else if (reviewDialog != null && model.selected != null) {
            ScrollView scrollView = reviewDialog.findViewById(R.id.gr_dialog_scroll);
            if (scrollView != null) {
                scrollView.removeAllViews();
                scrollView.addView(details(model.selected));
            }
        } else if (model.selected == null) dismissDetails();
    }

    private MaterialCardView reviewCard(JsonObject review, boolean preview) {
        MaterialCardView card = (MaterialCardView) getLayoutInflater().inflate(R.layout.item_google_review, list, false);
        set(card, R.id.gr_reviewer, text(review, "reviewer"));
        set(card, R.id.gr_review_date, date(text(review, "created"), false));
        rating(card.findViewById(R.id.gr_rating), number(review, "stars"));
        set(card, R.id.gr_comment, text(review, "comment"));
        if (preview) {
            set(card, R.id.gr_publication_status, getString(R.string.gr_attribution));
            card.findViewById(R.id.gr_feature).setVisibility(View.GONE);
        } else {
            TextView publication = card.findViewById(R.id.gr_publication_status);
            publication.setText(publicationLabel(review));
            bindCheckbox(card.findViewById(R.id.gr_feature), review);
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(v -> openDetails(review));
            if (split && text(review, "id").equals(text(model.selected, "id")))
                card.setStrokeColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorPrimary));
        }
        return card;
    }

    private void openDetails(JsonObject review) {
        model.select(review);
        if (split) return;
        dismissDetails();
        ScrollView scroll = new ScrollView(requireContext());
        scroll.setId(R.id.gr_dialog_scroll);
        scroll.addView(details(review));
        reviewDialog = new MaterialAlertDialogBuilder(requireContext())
                .setView(scroll).setPositiveButton("Close", null).show();
        reviewDialog.setOnDismissListener(dialog -> reviewDialog = null);
    }

    private LinearLayout details(JsonObject review) {
        LinearLayout content = column();
        int padding = dimension(R.dimen.gr_card_padding);
        content.setPadding(padding, padding, padding, padding);
        content.addView(title("Review Details"));
        content.addView(title(text(review, "reviewer")));
        content.addView(body(date(text(review, "created"), false)));
        if (!text(review, "created").equals(text(review, "updated")))
            content.addView(body("Updated " + date(text(review, "updated"), false)));
        TextView stars = body("");
        rating(stars, number(review, "stars"));
        content.addView(stars);
        content.addView(body(text(review, "comment").isEmpty() ? "No written comment." : text(review, "comment")));
        content.addView(body(getString(R.string.gr_attribution)));
        Uri maps = googleMaps(text(model.status, "mapsUrl"));
        if (maps != null) content.addView(button("View business on Google", () -> open(maps)));
        if (!text(review, "reply").isEmpty()) {
            content.addView(title("Owner response"));
            content.addView(body(text(review, "reply")));
        }
        content.addView(title("Website visibility"));
        content.addView(body(getString(R.string.gr_visibility_help)));
        MaterialCheckBox check = new MaterialCheckBox(requireContext());
        check.setText(R.string.gr_feature);
        check.setMinHeight(dimension(R.dimen.gr_touch_target));
        bindCheckbox(check, review);
        content.addView(check);
        content.addView(body(publicationLabel(review)));
        return content;
    }

    private void bindCheckbox(MaterialCheckBox check, JsonObject review) {
        check.setChecked(text(review, "id").equals(model.savingReview) ? model.desiredFeatured : flag(review, "featured"));
        check.setEnabled(model.savingReview == null && model.allowed() && !model.connection().equals("EXPIRED"));
        check.setOnCheckedChangeListener((button, checked) -> {
            if (!rendering) model.publication(review, checked);
        });
    }

    private String publicationLabel(JsonObject review) {
        if (text(review, "id").equals(model.savingReview)) return "Saving…";
        if (text(review, "id").equals(model.failedReview)) return "Save failed · Try again";
        return flag(review, "featured") ? "Featured on website" : "Not featured";
    }

    private void renderConnection() {
        int scroll = detailScroll.getScrollY();
        controls.removeAllViews();
        String state = model.connection();
        String name = text(model.status, "businessName");
        boolean configured = model.connectable();
        boolean hasLocation = !text(model.status, "location").isEmpty();
        int viewport = availableWidth - dimension(R.dimen.gr_page_padding) * 2;
        int inset = Math.max(0, (viewport - dimension(R.dimen.gr_connection_max_width)) / 2);
        controls.setPadding(inset, dimension(R.dimen.gr_gap), inset, dimension(R.dimen.gr_gap));
        LinearLayout panel = panel(controls);
        TextView heading = title(hasLocation && !name.isEmpty() ? name : getString(R.string.gr_connect_title));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        panel.addView(heading);
        if (!hasLocation) addSpaced(panel, body(getString(R.string.gr_connect_description)));
        else {
            String address = text(model.status, "locationAddress");
            if (!address.isEmpty()) addSpaced(panel, body(address));
            String lastSync = text(model.status, "lastSuccess");
            addSpaced(panel, body(lastSync.isEmpty() ? getString(R.string.gr_never_synced)
                    : getString(R.string.gr_last_synced, date(lastSync, true))));
        }
        TextView status = styledText(connectionLabel(), com.google.android.material.R.attr.textAppearanceLabelLarge);
        status.setTextColor(MaterialColors.getColor(status, com.google.android.material.R.attr.colorPrimary));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        addSpaced(panel, status);
        int explanation = diagnosticExplanation();
        if (explanation != 0) addSpaced(panel, body(getString(explanation)));
        String error = text(model.status, "error");
        if (!error.isEmpty() && configured) addSpaced(panel, body(error));
        MaterialButton connect = new MaterialButton(requireContext());
        connect.setText(hasLocation || state.equals("EXPIRED") ? "Reconnect" : getString(R.string.gr_connect_action));
        connect.setMinHeight(dimension(R.dimen.gr_touch_target));
        connect.setOnClickListener(v -> model.connect());
        boolean pending = state.equals("AUTHORIZATION_REQUIRED") || state.equals("AUTHORIZATION_RECEIVED");
        connect.setEnabled(configured && !model.busy && !model.checkingStatus);
        if (!pending || !configured) addSpaced(panel, connect);
        if (!configured && model.diagnostics != GoogleReviewsDiagnostics.CHECKING) {
            MaterialButton retry = button(getString(R.string.gr_retry_configuration), model::refresh);
            retry.setEnabled(!model.checkingStatus);
            panel.addView(retry);
        }
        if (configured && state.equals("AUTHORIZATION_REQUIRED")) {
            panel.addView(body("Complete consent in your browser, then return here."));
            panel.addView(button("Check authorization", model::refresh));
        }
        if (configured && state.equals("AUTHORIZATION_RECEIVED")) {
            panel.addView(body("Confirm that you authorized Nakorn Thai’s Google Account in the browser."));
            panel.addView(button("Confirm connection", model::finish));
        }
        if (configured && (hasLocation || state.equals("LOCATION_REQUIRED") || state.equals("EXPIRED"))) {
            if (!state.equals("EXPIRED"))
                panel.addView(button(name.isEmpty() ? "Load locations" : "Change location", model::loadLocations));
            panel.addView(button("Disconnect", () -> new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Disconnect Google Business Profile?")
                    .setMessage("StaffPlatform will stop syncing and displaying reviews from this connection. Saved selections can be used if you connect the same location again.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Disconnect", (dialog, which) -> model.disconnect()).show()));
        }
        if (configured && model.locations != null) {
            LinearLayout locations = panel(controls);
            locations.addView(title("Choose a business location"));
            if (model.locations.isEmpty()) locations.addView(body("No accessible Google Business Profile locations were found."));
            for (JsonObject location : model.locations) {
                String address = text(location, "address");
                String label = text(location, "title") + (address.isEmpty() ? "" : "\n" + address);
                MaterialButton option = button(label, () -> model.chooseLocation(text(location, "resource")));
                option.setEnabled(!model.busy);
                locations.addView(option);
            }
        }
        ScrollView currentScroll = detailScroll;
        currentScroll.post(() -> { if (renderedTab == 1 && detailScroll == currentScroll) currentScroll.scrollTo(0, scroll); });
    }

    private void renderWebsite() {
        int scroll = detailScroll.getScrollY();
        controls.removeAllViews();
        LinearLayout settings = panel(controls);
        settings.addView(title("Homepage display"));
        if (model.settings == null) {
            settings.addView(body("Loading display settings…"));
            return;
        }
        if (settingsBaseline != model.settings) {
            settingsBaseline = model.settings;
            editEnabled = flag(model.settings, "enabled");
            editMaximum = number(model.settings, "maximum");
            editOrdering = text(model.settings, "ordering").equals("ROTATE") ? 1 : 0;
        }
        MaterialSwitch enabled = new MaterialSwitch(requireContext());
        enabled.setText("Enable featured Google reviews");
        enabled.setChecked(editEnabled);
        enabled.setOnCheckedChangeListener((button, checked) -> editEnabled = checked);
        enabled.setMinHeight(dimension(R.dimen.gr_touch_target));
        settings.addView(enabled);
        settings.addView(body("Allow the public website to display reviews selected by the restaurant owner."));
        if (!flag(model.status, "publicUseApproved")) settings.addView(body(getString(R.string.gr_public_pending)));
        settings.addView(title("Maximum displayed reviews"));
        MaterialButtonToggleGroup sizes = new MaterialButtonToggleGroup(requireContext());
        sizes.setSingleSelection(true);
        sizes.setSelectionRequired(true);
        int selectedSize = View.NO_ID;
        for (int size : new int[]{3, 6, 9}) {
            MaterialButton option = button(Integer.toString(size), null);
            option.setId(View.generateViewId());
            option.setTag(size);
            sizes.addView(option, new LinearLayout.LayoutParams(0, -2, 1));
            if (editMaximum == size) selectedSize = option.getId();
        }
        if (selectedSize != View.NO_ID) sizes.check(selectedSize);
        sizes.addOnButtonCheckedListener((group, id, checked) -> {
            if (checked) editMaximum = (Integer) group.findViewById(id).getTag();
        });
        settings.addView(sizes);
        Spinner order = spinner(settings, "Review ordering",
                new String[]{"Newest selected first", "Rotate selected reviews"},
                editOrdering);
        order.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                editOrdering = position;
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        MaterialButton save = button(model.busy ? "Saving…" : "Save display settings", () -> {
            View chosen = sizes.findViewById(sizes.getCheckedButtonId());
            if (chosen != null) model.saveSettings(enabled.isChecked(), (Integer) chosen.getTag(),
                    order.getSelectedItemPosition() == 1);
        });
        save.setEnabled(!model.busy);
        settings.addView(save);
        settings.addView(body(getString(R.string.gr_selected_count, model.featured)));
        settings.addView(button("Manage Featured Reviews", model::showFeatured));
        LinearLayout preview = panel(controls);
        preview.addView(title("Homepage preview"));
        preview.addView(body(getString(R.string.gr_curated)));
        if (model.preview.isEmpty()) {
            preview.addView(title("No featured reviews selected"));
            preview.addView(body("Select reviews in the Reviews tab to prepare your homepage testimonials."));
        }
        for (JsonElement review : model.preview) preview.addView(reviewCard(review.getAsJsonObject(), true));
        ScrollView currentScroll = detailScroll;
        currentScroll.post(() -> { if (renderedTab == 2 && detailScroll == currentScroll) currentScroll.scrollTo(0, scroll); });
    }

    private Spinner spinner(LinearLayout form, String label, String[] options, int selected) {
        form.addView(body(label));
        Spinner spinner = new Spinner(requireContext());
        spinner.setContentDescription(label);
        spinner.setMinimumHeight(dimension(R.dimen.gr_touch_target));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item,
                Arrays.asList(options));
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        form.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
        return spinner;
    }

    private void addSpaced(LinearLayout parent, View child) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(8);
        parent.addView(child, params);
    }

    private LinearLayout panel(LinearLayout parent) {
        MaterialCardView card = card();
        LinearLayout content = column();
        int padding = dimension(R.dimen.gr_card_padding);
        content.setPadding(padding, padding, padding, padding);
        card.addView(content);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dimension(R.dimen.gr_gap);
        parent.addView(card, params);
        return content;
    }

    private MaterialCardView card() {
        MaterialCardView view = new MaterialCardView(requireContext());
        view.setRadius(dimension(R.dimen.gr_card_radius));
        view.setCardElevation(0);
        view.setStrokeWidth(dp(1));
        view.setStrokeColor(MaterialColors.getColor(view, com.google.android.material.R.attr.colorOutlineVariant));
        view.setCardBackgroundColor(MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurface));
        return view;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(requireContext());
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private MaterialButton button(String label, Runnable action) {
        MaterialButton view = new MaterialButton(requireContext(), null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        view.setText(label);
        view.setMinHeight(dimension(R.dimen.gr_touch_target));
        if (action != null) view.setOnClickListener(v -> action.run());
        return view;
    }

    private TextView title(String value) { return styledText(value, com.google.android.material.R.attr.textAppearanceTitleMedium); }
    private TextView body(String value) { return styledText(value, com.google.android.material.R.attr.textAppearanceBodyMedium); }

    private TextView styledText(String value, int appearance) {
        TextView view = new TextView(requireContext());
        android.util.TypedValue style = new android.util.TypedValue();
        if (requireContext().getTheme().resolveAttribute(appearance, style, true))
            TextViewCompat.setTextAppearance(view, style.resourceId);
        view.setText(value);
        return view;
    }

    private void rating(TextView view, int score) {
        int stars = Math.max(0, Math.min(5, score));
        StringBuilder visual = new StringBuilder(5);
        for (int i = 0; i < 5; i++) visual.append(i < stars ? '★' : '☆');
        view.setText(visual);
        view.setContentDescription(getString(R.string.gr_rating_description, stars));
        view.setTextColor(ContextCompat.getColor(requireContext(), R.color.gr_stars));
    }

    private static void set(View view, int id, String value) {
        ((TextView) view.findViewById(id)).setText(value);
    }

    private static String date(String value, boolean includeTime) {
        if (value.isEmpty()) return "—";
        try {
            DateTimeFormatter format = includeTime ? DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                    : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);
            return format.withZone(ZoneId.systemDefault()).format(Instant.parse(value));
        } catch (RuntimeException malformed) { return "—"; }
    }

    private static Uri googleMaps(String location) {
        Uri uri = Uri.parse(location);
        String host = uri.getHost(), path = uri.getPath();
        if (!"https".equals(uri.getScheme()) || uri.getPort() != -1 || uri.getUserInfo() != null) return null;
        if ("maps.google.com".equals(host) || "maps.app.goo.gl".equals(host)
                || ("www.google.com".equals(host) && path != null && path.startsWith("/maps/"))) return uri;
        return null;
    }

    private void open(Uri uri) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (ActivityNotFoundException missing) {
            Toast.makeText(requireContext(), "A browser is required to connect Google.", Toast.LENGTH_LONG).show();
        }
    }

    private int dimension(int id) { return getResources().getDimensionPixelSize(id); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void dismissDetails() {
        if (reviewDialog != null) reviewDialog.dismiss();
        reviewDialog = null;
    }

    @Override public void onDestroyView() {
        dismissDetails();
        renderedTab = -2;
        availableWidth = 0;
        binding = null;
        search = null;
        list = detail = controls = null;
        settingsBaseline = null;
        listScroll = detailScroll = null;
        Arrays.fill(stats, null);
        super.onDestroyView();
    }
}
