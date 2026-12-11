package com.youngkinggrafixx.livetv;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.webkit.*;
import android.widget.Toast;
import android.view.View;

public class MainActivity extends Activity {
    private WebView web;
    private static final String HOME="file:///android_asset/index.html";
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(10,17,15));
        getWindow().setNavigationBarColor(Color.rgb(10,17,15));
        if (android.os.Build.VERSION.SDK_INT >= 35) getWindow().getDecorView().setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        web=new WebView(this); web.setBackgroundColor(Color.rgb(10,17,15));
        WebSettings s=web.getSettings(); s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowContentAccess(false);s.setAllowFileAccess(false);
        s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){
                if(!req.isForMainFrame())return true; return route(req.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return route(Uri.parse(url));}
        });
        setContentView(web);
        web.loadUrl(HOME);
    }
    private boolean route(Uri uri){
        if(HOME.equals(uri.toString()))return false;
        if("https".equalsIgnoreCase(uri.getScheme())){
            try {startActivity(new Intent(Intent.ACTION_VIEW,uri));}
            catch(ActivityNotFoundException e){Toast.makeText(this,"Install a web browser to open this provider.",Toast.LENGTH_LONG).show();}
        }
        return true;
    }
    @Override public void onDestroy(){if(web!=null){web.destroy();web=null;}super.onDestroy();}
}
