package net.kdt.pojavlaunch.dashboard;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;

/** Hosts the packaged RW dashboard while keeping the existing launcher engine intact. */
public class DashboardFragment extends Fragment {
    public static final String TAG = "RW_DASHBOARD_FRAGMENT";
    private static final String DASHBOARD_URL = "file:///android_asset/launcher-ui/index.html";

    private WebView webView;
    private LauncherBridge bridge;
    private boolean dashboardLoaded;
    private boolean showSignInWhenReady;

    public DashboardFragment() {
        super(R.layout.fragment_dashboard);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        webView = view.findViewById(R.id.dashboard_webview);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setBuiltInZoomControls(false);
        webView.getSettings().setDisplayZoomControls(false);
        dashboardLoaded = false;
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // The dashboard is packaged locally. Do not navigate away to arbitrary content.
                return url == null || !url.startsWith("file:///android_asset/launcher-ui/");
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (DASHBOARD_URL.equals(url)) {
                    dashboardLoaded = true;
                    showPendingSignIn();
                }
            }
        });
        if (getActivity() != null) {
            bridge = new LauncherBridge(getActivity());
            webView.addJavascriptInterface(bridge, "AndroidBridge");
        }
        webView.loadUrl(DASHBOARD_URL);
    }

    /** Opens the packaged account chooser without replacing the dashboard fragment. */
    public void showAuthPage() {
        showSignInWhenReady = true;
        if (webView != null) webView.post(this::showPendingSignIn);
    }

    private void showPendingSignIn() {
        if (webView == null || !dashboardLoaded || !showSignInWhenReady) return;
        showSignInWhenReady = false;
        webView.evaluateJavascript(
                "if (window.__rwDashboardShowPage) { window.__rwDashboardShowPage('signinPage'); }", null);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            if (dashboardLoaded) {
                // Native login can finish and return here; refresh the real account summary.
                webView.evaluateJavascript(
                        "if (window.__rwDashboardRefreshAccounts) { window.__rwDashboardRefreshAccounts(); }", null);
                webView.evaluateJavascript(
                        "if (window.__rwDashboardRefreshSettings) { window.__rwDashboardRefreshSettings(); }", null);
            }
        }
    }

    @Override
    public void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        dashboardLoaded = false;
        showSignInWhenReady = false;
        if (webView != null) {
            webView.removeJavascriptInterface("AndroidBridge");
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        if (bridge != null) {
            bridge.close();
            bridge = null;
        }
        super.onDestroyView();
    }
}
