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
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                // The dashboard is packaged locally. Do not navigate away to arbitrary content.
                return url == null || !url.startsWith("file:///android_asset/launcher-ui/");
            }
        });
        if (getActivity() != null) {
            bridge = new LauncherBridge(getActivity());
            webView.addJavascriptInterface(bridge, "AndroidBridge");
        }
        webView.loadUrl(DASHBOARD_URL);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    public void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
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
