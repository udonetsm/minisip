package ru.minisip.app;
import static ru.minisip.app.settings.UiKit.button;
import static ru.minisip.app.settings.UiKit.card;
import static ru.minisip.app.settings.UiKit.row;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import ru.minisip.R;
import ru.minisip.app.settings.AppPicker;
import ru.minisip.app.settings.CallHistory;
import ru.minisip.app.settings.CardReorder;
import ru.minisip.app.settings.DeleteReveal;
import ru.minisip.app.settings.Dialer;
import ru.minisip.app.settings.FieldBinder;
import ru.minisip.app.settings.HostResolver;
import ru.minisip.app.settings.LogSaver;
import ru.minisip.app.settings.ReferDialog;
import ru.minisip.app.settings.SipSection;
import ru.minisip.app.settings.UiKit;
import ru.minisip.app.settings.UpdateFooter;
import ru.minisip.app.settings.VpnOptions;
import ru.minisip.app.settings.VpnSection;
import ru.minisip.update.Update;

/**
 * Settings card fragment handling SIP account, call controls, and VPN configuration.
 * Programmatically constructs Material 3 UI widgets without XML layout resources.
 */
public final class SettingsFragment extends Fragment {

    private static final String ARG_PAGE = "page";
    /* Card tags are persisted in the "blockOrder" preference. */
    private static final int CARD_SIP = 0;
    private static final int CARD_CALL = 1;
    private static final int CARD_VPN = 2;

    private App app;
    private SharedPreferences prefs;
    private int page;                  // page index; determines preferences file and connection permission
    private FieldBinder fields;

    /* View-bound references; cleared in onDestroyView. */
    private SipSection sip;
    private Dialer dialer;
    private CallHistory callHistory;
    private VpnSection vpn;
    private UpdateFooter footer;
    private DeleteReveal deleteReveal;
    private LogView sipLog;
    private LogView vpnLog;
    private LogView updateLog;

    private final Set<String> expandedSessions = new HashSet<>();
    /**
     * Bridges LogBuffer updates to call history display.
     */
    private final Runnable callLogUpdate = () -> {
        if (app != null && callHistory != null) {
            callHistory.show(app.callLog().text());
        }
    };
    /**
     * Retained runnable reference to unregister callback in onPause.
     */
    private final Runnable renderer = this::render;
    private final ActivityResultLauncher<String> micPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted && sip != null) sip.setStatus("Microphone permission required");
            });
    /* Created during initialization: it registers the storage permission launcher. */
    private final LogSaver logSaver = LogSaver.create(this);

    static SettingsFragment create(int page) {
        Bundle a = new Bundle();
        a.putInt(ARG_PAGE, page);
        SettingsFragment f = new SettingsFragment();
        f.setArguments(a);
        return f;
    }

    private static String text(TextInputEditText e) {
        return e.getText() == null ? "" : e.getText().toString();
    }

    @Override
    public void onCreate(@Nullable Bundle b) {
        super.onCreate(b);
        app = (App) requireActivity().getApplication();
        page = requireArguments().getInt(ARG_PAGE, 0);
        prefs = PageStore.prefs(requireContext(), page);       // each page has isolated preferences
        fields = FieldBinder.create(prefs, this::onFieldSaved);
    }

    @NonNull
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle b) {
        Context ctx = requireContext();

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        col.setPadding(pad, pad, pad, pad);

        View[] cards = {createSipCard(ctx), createCallCard(ctx), createVpnCard(ctx)};
        // Adds cards to the layout in the saved order; long press drags them
        CardReorder.attach(col, cards,
                prefs.getString("blockOrder", CARD_SIP + "," + CARD_CALL + "," + CARD_VPN), dp(16),
                order -> prefs.edit().putString("blockOrder", order).apply());

        // Version string below all blocks. Long press (1 s) opens the update channel dialog.
        addFooter(ctx, col);
        MaterialButton deleteBtn = addDeleteButton(col);

        // Auto-saves input field values immediately to sync profiles
        forEachField(fields::autoSave);

        deleteReveal = DeleteReveal.create(ctx, col, deleteBtn,
                () -> PageStore.count(requireContext()) > 1);
        return wrapInPageCard(ctx, deleteReveal.view());
    }

    private View createSipCard(Context ctx) {
        sipLog = new LogView(ctx, app.sipLog());
        sip = SipSection.create(ctx, CARD_SIP, prefs.getString("server", ""), prefs.getString("login", ""),
                prefs.getString("pass", ""), sipLog.toggle, sipLog.panel, new SipSection.Events() {
            @Override
            public void onConnect(String host, int port, String login, String password) {
                app.connect(page, host, port, login, password);
            }

            @Override
            public void onDisconnect() {
                app.disconnect(page);
            }

            @Override
            public void onRefers() {
                showRefersDialog();
            }
        });
        return sip.view();
    }

    /** Dialer and call history. */
    private View createCallCard(Context ctx) {
        LinearLayout callContent = new LinearLayout(ctx);
        MaterialCardView callCard = card(callContent, CARD_CALL);
        dialer = Dialer.create(ctx, new Dialer.Events() {
            @Override
            public void onCallClick() {
                if (app.state() != App.IDLE) {
                    app.hangup(page);
                } else {
                    doCall();
                }
            }

            @Override
            public void onMuteClick() {
                toggleMute();
            }

            @Override
            public void onSpeakerClick() {
                pickSpeaker(!prefs.getBoolean("speaker", false));
            }
        });
        callContent.addView(dialer.view(), row(0));

        callHistory = CallHistory.create(ctx, expandedSessions, new CallHistory.Events() {
            @Override
            public String logText() {
                return app.callLog().text();
            }

            @Override
            public void onSaveToFile() {
                logSaver.save("calls", app.callLog().text());
            }

            @Override
            public void onClearRequested() {
                confirmClearCallHistory();
            }

            @Override
            public void onNumberSelected(String selected) {
                dialer.setNumber(selected);
            }
        });

        LinearLayout.LayoutParams chwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chwLp.topMargin = dp(8);
        callContent.addView(callHistory.view(), chwLp);
        return callCard;
    }

    private View createVpnCard(Context ctx) {
        String[] keys = vpnKeys();
        String[] vpnValues = new String[VpnSection.FIELD_COUNT];
        for (int i = 0; i < vpnValues.length; i++) {
            vpnValues[i] = prefs.getString(keys[i], "");
        }
        vpnLog = new LogView(ctx, app.vpnLog());
        vpn = VpnSection.create(ctx, CARD_VPN, vpnValues, vpnLog.toggle, vpnLog.panel, new VpnSection.Events() {
            @Override
            public void onConnect() {
                doVpnConnect();
            }

            @Override
            public void onDisconnect() {
                app.vpnDisconnect(page);
            }

            @Override
            public void onPickApps() {
                pickApps();
            }
        });
        return vpn.view();
    }

    private void addFooter(Context ctx, LinearLayout col) {
        updateLog = new LogView(ctx, app.updateLog());
        footer = UpdateFooter.create(ctx, updateLog.toggle, updateLog.panel, new UpdateFooter.Events() {
            @Override
            public boolean isPrerelease() {
                return "prerelease".equals(app.update().channel());
            }

            @Override
            public void onChannelSelected(boolean prerelease) {
                app.update().setChannel(prerelease ? "prerelease" : "stable");
            }

            @Override
            public void onCheckRequested() {
                app.update().check(checkListener);
            }
        });
        col.addView(footer.view(), row(dp(8)));
    }

    private MaterialButton addDeleteButton(LinearLayout col) {
        MaterialButton deleteBtn = button(col, "Delete Page", v -> confirmDeletePage());
        deleteBtn.setIconResource(R.drawable.ic_delete);
        deleteBtn.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        deleteBtn.setContentDescription("Delete page");
        deleteBtn.setIconTint(ColorStateList.valueOf(0xFFFFFFFF));
        deleteBtn.setBackgroundColor(0xFFD32F2F);
        deleteBtn.setTextColor(0xFFFFFFFF);
        deleteBtn.setVisibility(View.GONE);
        return deleteBtn;
    }

    /** Page card container with surrounding margins showing main activity background. */
    private View wrapInPageCard(Context ctx, View content) {
        MaterialCardView card = new MaterialCardView(ctx);
        card.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout root = new FrameLayout(ctx);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int gap = dp(8);
        lp.setMargins(gap, gap, gap, gap);
        root.addView(card, lp);
        return root;
    }

    /** Preference keys of the VPN fields, indexed by the {@link VpnSection} field constants. */
    private static String[] vpnKeys() {
        String[] keys = new String[VpnSection.FIELD_COUNT];
        keys[VpnSection.SERVER] = "vpnServer";
        keys[VpnSection.LOGIN] = "vpnLogin";
        keys[VpnSection.PASSWORD] = "vpnPass";
        keys[VpnSection.KEY] = "vpnKey";
        keys[VpnSection.CA] = "vpnCa";
        keys[VpnSection.HEALTHCHECK] = "vpnHealthcheck";
        keys[VpnSection.PING_INTERVAL] = "vpnPingInterval";
        return keys;
    }

    private interface FieldAction {
        void apply(TextInputEditText field, String key);
    }

    /** Applies the action to every input field and its preference key. */
    private void forEachField(FieldAction action) {
        action.apply(sip.serverField(), "server");
        action.apply(sip.loginField(), "login");
        action.apply(sip.passwordField(), "pass");
        String[] keys = vpnKeys();
        for (int i = 0; i < keys.length; i++) {
            action.apply(vpn.field(i), keys[i]);
        }
    }

    @Override
    public void onDestroyView() {
        if (deleteReveal != null) {
            deleteReveal.release();     // cancel the pending gesture before the view goes away
            deleteReveal = null;
        }
        super.onDestroyView();
        sipLog = null;
        vpnLog = null;
        updateLog = null;
        callHistory = null;
        sip = null;
        vpn = null;
        if (dialer != null) {
            dialer.release();
            dialer = null;
        }
        if (footer != null) {
            footer.release();
            footer = null;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        forEachField(fields::load);
        if (vpnLog != null) {
            vpnLog.onClear = () -> app.vpnLog().clear();
            vpnLog.onSave = () -> logSaver.save("vpn", app.vpnLog().text());
            vpnLog.setActive(vpnLog.toggle.isChecked());
        }
        if (app != null) {
            callLogUpdate.run();
            app.callLog().setListener(callLogUpdate);
        }
        if (sipLog != null) {
            sipLog.onClear = () -> app.sipLog().clear();
            sipLog.onSave = () -> logSaver.save("sip", app.sipLog().text());
            sipLog.setActive(sipLog.toggle.isChecked());
        }
        if (updateLog != null) {
            updateLog.onClear = () -> app.updateLog().clear();
            updateLog.onSave = () -> logSaver.save("update", app.updateLog().text());
            updateLog.setActive(updateLog.toggle.isChecked());
        }
        app.onChange = renderer;     // visible settings page subscribes to App state changes
        render();
    }

    @Override
    public void onPause() {
        if (vpnLog != null) vpnLog.setActive(false);
        if (app != null) app.callLog().setListener(null);
        if (sipLog != null) sipLog.setActive(false);
        if (updateLog != null) updateLog.setActive(false);
        if (app.onChange == renderer) app.onChange = null;
        super.onPause();
    }

    // ---------- Actions ----------

    private void doCall() {
        String n = dialer.number().trim();
        if (n.isEmpty()) return;
        if (requireContext().checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO);
            sip.setStatus("Microphone permission required");
            return;
        }
        app.setSpeaker(prefs.getBoolean("speaker", false));   // audio route selected for page
        app.setMute(prefs.getBoolean("muted", false));
        app.dial(page, n);
    }

    private void toggleMute() {
        boolean muted = !prefs.getBoolean("muted", false);
        prefs.edit().putBoolean("muted", muted).apply();
        if (app.allowed(page)) app.setMute(muted);
        render();
    }

    /**
     * Local update check listener.
     */
    private final Update.Listener checkListener = new Update.Listener() {
        @Override
        public void onChecked(Update.Result r) {
            if (r == null || r.hasUpdate) return;   // update bar handling delegated to MainActivity
            Context ctx = getContext();
            if (ctx == null) return;                // the check finished after the fragment was detached
            if (r.noStable) {
                MainActivity.showCustomConfirmDialog(ctx,
                        "No stable versions yet",
                        "Check pre-releases?",
                        () -> {
                            app.update().setChannel("prerelease");
                            app.update().check(checkListener);
                        },
                        null);
                return;
            }
            Toast.makeText(ctx, "You have the latest version", Toast.LENGTH_SHORT).show();
        }
        // onError handled by MainActivity Toast notification
    };

    private void doVpnConnect() {
        String h = vpnText(VpnSection.SERVER).trim();
        String id = vpnText(VpnSection.LOGIN).trim();
        String pw = vpnText(VpnSection.PASSWORD);
        String key = vpnText(VpnSection.KEY);
        if (h.isEmpty() || id.isEmpty() || (pw.isEmpty() && key.isEmpty())) {
            vpn.setStatus("VPN: fill in server, login and password (or a pre-shared key)");
            return;
        }
        if (!app.allowed(page)) return;
        // false — system permission dialog shown; result delivered via MainActivity to onVpnConsent
        if (app.vpnConsent(requireActivity(), MainActivity.REQ_VPN)) vpnStart();
    }

    /**
     * Callback invoked when system VPN consent result is returned.
     */
    void onVpnConsent(boolean granted) {
        if (!granted) app.vpnDenied(page);
        else if (vpn != null) vpnStart();   // vpnStart reads the input fields
    }

    private void vpnStart() {
        int pingSec = VpnOptions.pingSeconds(vpnText(VpnSection.PING_INTERVAL).trim());
        if (pingSec == VpnOptions.PING_OUT_OF_RANGE) {
            vpn.setStatus("VPN: ping interval must be between 5 and 9 sec (or 0 for default 5 sec)");
            return;
        }
        if (pingSec == VpnOptions.PING_NOT_A_NUMBER) {
            vpn.setStatus("VPN: invalid ping interval number");
            return;
        }

        // Capture everything now: the view may be gone by the time the host name is resolved.
        String server = vpnText(VpnSection.SERVER).trim();
        String login = vpnText(VpnSection.LOGIN).trim();
        String password = vpnText(VpnSection.PASSWORD);
        String key = vpnText(VpnSection.KEY);
        String ca = vpnText(VpnSection.CA);
        String apps = prefs.getString("vpnApps", "");
        String host = VpnOptions.healthcheckHost(vpnText(VpnSection.HEALTHCHECK).trim(), server);
        HostResolver.Callback connect = ip ->
                app.vpnConnect(page, server, login, password, key, ca, apps, ip, pingSec);
        if (VpnOptions.isIpv4(host)) {
            connect.onResolved(host);
            return;
        }

        vpn.setStatus("VPN: resolving healthcheck IP...");
        HostResolver.resolveIpv4(host, ip -> {
            if (getActivity() == null) return;
            if (ip == null) {
                app.vpnError(page, "VPN: failed to resolve healthcheck IP (" + host + ")");
                return;
            }
            connect.onResolved(ip);
        });
    }

    /**
     * Shows dialog for selecting split tunneling app package list.
     */
    private void pickApps() {
        AppPicker.show(requireContext(), prefs.getString("vpnApps", ""), packages -> {
            prefs.edit().putString("vpnApps", packages).apply();
            render();
        });
    }

    /**
     * Toggles speakerphone vs earpiece audio route immediately.
     */
    private void pickSpeaker(boolean speaker) {
        prefs.edit().putBoolean("speaker", speaker).apply();
        if (app.allowed(page)) app.setSpeaker(speaker);
        render();
    }

    /**
     * Displays interactive blind transfer contacts dialog.
     */
    private void showRefersDialog() {
        final Context ctx = requireContext();
        ReferDialog.create(ctx, new ReferDialog.Events() {
            @Override
            public String[][] load() {
                List<PageStore.Refer> saved = PageStore.refers(ctx, page);
                String[][] result = new String[saved.size()][];
                for (int i = 0; i < result.length; i++) {
                    result[i] = new String[]{saved.get(i).login, saved.get(i).name};
                }
                return result;
            }

            @Override
            public void save(String[][] refers) {
                List<PageStore.Refer> converted = new ArrayList<>();
                for (String[] r : refers) {
                    converted.add(new PageStore.Refer(r[0], r[1]));
                }
                PageStore.setRefers(ctx, page, converted);
            }

            @Override
            public void onTransferRequested(String login, Runnable closeDialog) {
                confirmTransfer(ctx, login, closeDialog);
            }
        }).show();
    }

    private void confirmTransfer(Context ctx, String login, Runnable closeDialog) {
        if (app.state() != App.TALK || app.lastPage() != page) {
            Toast.makeText(ctx, "No active call", Toast.LENGTH_SHORT).show();
            return;
        }
        MainActivity.showCustomConfirmDialog(ctx,
                "Transfer call",
                "Transfer to " + login + "?",
                () -> {
                    app.transfer(page, login);
                    closeDialog.run();
                },
                null);
    }

    private void confirmClearCallHistory() {
        MainActivity.showCustomConfirmDialog(requireContext(),
                "Clear call history",
                "Delete all call records?",
                () -> {
                    app.callLog().clear();
                    if (callHistory != null) callHistory.show("");
                },
                null);
    }

    private void render() {
        if (getView() == null || sip == null) return;
        // Connection owned by single active page; other pages cannot view or control another session.
        boolean mine = app.lastPage() == page;
        boolean other = app.busy() && !mine;
        boolean idle = !mine || app.state() == App.IDLE;
        renderCall(mine, other, idle);
        renderVpn(mine, other, idle);
    }

    private void renderCall(boolean mine, boolean other, boolean idle) {
        boolean inCall = app.state() != App.IDLE;
        boolean reg = mine && app.registered(), conn = mine && app.connecting();
        sip.render(!other && !inCall && !reg && !conn, !other && idle && !reg && !conn, reg || conn,
                mine ? app.status() : other ? busyText() : "Disconnected");
        dialer.render(!other && !inCall, !other && (inCall || reg), inCall,
                !other, prefs.getBoolean("muted", false), prefs.getBoolean("speaker", false));
    }

    /** VPN: connect available when inactive and no call; disconnect available when active/connecting. */
    private void renderVpn(boolean mine, boolean other, boolean idle) {
        boolean vUp = mine && app.vpnUp(), vConn = mine && app.vpnConnecting();
        String saved = prefs.getString("vpnApps", "").trim();
        int extraApps = saved.isEmpty() ? 0 : saved.split("\\s+").length;
        String vpnDetails = !vUp ? null
                : "MOBIKE: " + (app.vpnMobike() ? "Active" : "Not supported") + " | DPD: " + app.vpnDpd();
        // split tunneling is applied on connection start
        vpn.render(!other && !vUp && !vConn, extraApps, !other && idle && !vUp && !vConn, vUp || vConn,
                mine ? app.vpnStatus() : other ? busyText() : "VPN: disconnected", vpnDetails);
    }

    private String busyText() {
        return "Busy: session in use by page " + (app.lastPage() + 1);
    }

    /**
     * Server and login configuration determines page creation eligibility.
     */
    private void onFieldSaved(String key) {
        if (key.equals("server") || key.equals("login")) {
            if (getActivity() instanceof MainActivity)
                ((MainActivity) getActivity()).pagesChanged();
        }
    }

    private void confirmDeletePage() {
        if (PageStore.count(requireContext()) <= 1) return;
        MainActivity.showCustomConfirmDialog(requireContext(),
                "Delete Page",
                "Are you sure you want to delete page " + (page + 1) + "?",
                () -> {
                    if (getActivity() instanceof MainActivity) {
                        ((MainActivity) getActivity()).pageDeleted(page);
                    }
                },
                null);
    }

    private String vpnText(int field) {
        return text(vpn.field(field));
    }

    private int dp(int v) {
        return UiKit.dp(requireContext(), v);
    }
}
