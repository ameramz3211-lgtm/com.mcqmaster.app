package com.mcqmaster.app;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AdMob for MCQ Master: a banner on the home, levels, questions and progress screens (never
 * during a quiz), a full-screen ad after every second finished quiz, and rewarded videos the
 * user chooses to watch: 50 free XP on the home screen, or 3 hearts back in a level.
 * Ads are asked for only after Google's consent form (UMP) allows it. Debug builds use
 * Google's test ad units so the developer never clicks real ads.
 */
final class Ads {
    private static final boolean TEST = BuildConfig.DEBUG;
    private static final String BANNER = TEST ? "ca-app-pub-3940256099942544/9214589741" : "ca-app-pub-6792852084894242/3085576643";
    private static final String INTERSTITIAL = TEST ? "ca-app-pub-3940256099942544/1033173712" : "ca-app-pub-6792852084894242/9288343719";
    private static final String REWARDED = TEST ? "ca-app-pub-3940256099942544/5224354917" : "ca-app-pub-6792852084894242/6688558540";
    private static final int QUIZZES_PER_INTERSTITIAL = 2;

    private final Activity act;
    private final WebView web;
    private final FrameLayout bannerBox;
    private final ConsentInformation consent;
    private final AtomicBoolean started = new AtomicBoolean(false);

    private AdView banner;
    private InterstitialAd interstitial;
    private RewardedAd rewarded;
    private volatile boolean rewardedLoaded = false;
    private volatile boolean privacyRequired = false;
    private boolean showBanner = true;
    private int quizzesDone = 0;

    Ads(Activity act, WebView web, FrameLayout bannerBox) {
        this.act = act;
        this.web = web;
        this.bannerBox = bannerBox;
        this.consent = UserMessagingPlatform.getConsentInformation(act);
    }

    /** Ask for consent where the law needs it, then start the ads. */
    void begin() {
        ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
        consent.requestConsentInfoUpdate(act, params,
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(act, formError -> {
                    privacyRequired = consent.getPrivacyOptionsRequirementStatus()
                            == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
                    if (consent.canRequestAds()) start();
                }),
                requestError -> { if (consent.canRequestAds()) start(); });
        if (consent.canRequestAds()) start();
    }

    private void start() {
        if (started.getAndSet(true)) return;
        new Thread(() -> {
            MobileAds.initialize(act, status -> { });
            act.runOnUiThread(() -> { loadBanner(); loadInterstitial(); loadRewarded(); });
        }).start();
    }

    private void loadBanner() {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int widthDp = (int) (dm.widthPixels / dm.density);
        banner = new AdView(act);
        banner.setAdUnitId(BANNER);
        banner.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(act, widthDp));
        bannerBox.removeAllViews();
        bannerBox.addView(banner);
        banner.loadAd(new AdRequest.Builder().build());
        bannerBox.setVisibility(showBanner ? View.VISIBLE : View.GONE);
    }

    private void loadInterstitial() {
        InterstitialAd.load(act, INTERSTITIAL, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
            @Override public void onAdLoaded(@NonNull InterstitialAd ad) { interstitial = ad; }
            @Override public void onAdFailedToLoad(@NonNull LoadAdError e) { interstitial = null; }
        });
    }

    private void loadRewarded() {
        RewardedAd.load(act, REWARDED, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
            @Override public void onAdLoaded(@NonNull RewardedAd ad) {
                rewarded = ad; rewardedLoaded = true;
                web.evaluateJavascript("window.__adsReady&&window.__adsReady()", null);
            }
            @Override public void onAdFailedToLoad(@NonNull LoadAdError e) { rewarded = null; rewardedLoaded = false; }
        });
    }

    private void tellPage(boolean earned) {
        web.evaluateJavascript("window.__adReward&&window.__adReward(" + earned + ")", null);
    }

    void onPause() { if (banner != null) banner.pause(); }
    void onResume() { if (banner != null) banner.resume(); }
    void onDestroy() { if (banner != null) banner.destroy(); }

    // ---- Called from the page (window.MCQAds) ----

    /** The page switched screens: no banner while a quiz or its result is on screen. */
    @JavascriptInterface
    public void view(String name) {
        act.runOnUiThread(() -> {
            showBanner = !"quiz".equals(name) && !"result".equals(name);
            bannerBox.setVisibility(showBanner && banner != null ? View.VISIBLE : View.GONE);
        });
    }

    /** A quiz has just finished: every third one shows a full-screen ad before the result. */
    @JavascriptInterface
    public void quizDone() {
        act.runOnUiThread(() -> {
            quizzesDone++;
            if (quizzesDone % QUIZZES_PER_INTERSTITIAL != 0 || interstitial == null) return;
            InterstitialAd ad = interstitial;
            interstitial = null;
            ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override public void onAdDismissedFullScreenContent() { loadInterstitial(); }
                @Override public void onAdFailedToShowFullScreenContent(@NonNull AdError e) { loadInterstitial(); }
            });
            ad.show(act);
        });
    }

    @JavascriptInterface
    public boolean rewardedReady() { return rewardedLoaded; }

    /** Plays the rewarded video; the page hears back through window.__adReward(true|false). */
    @JavascriptInterface
    public void showRewarded() {
        act.runOnUiThread(() -> {
            RewardedAd ad = rewarded;
            if (ad == null) { tellPage(false); return; }
            rewarded = null;
            rewardedLoaded = false;
            final boolean[] earned = {false};
            ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override public void onAdDismissedFullScreenContent() { tellPage(earned[0]); loadRewarded(); }
                @Override public void onAdFailedToShowFullScreenContent(@NonNull AdError e) { tellPage(false); loadRewarded(); }
            });
            ad.show(act, reward -> earned[0] = true);
        });
    }

    @JavascriptInterface
    public boolean privacyRequired() { return privacyRequired; }

    /** Lets the user change their ad consent from the app's menu. */
    @JavascriptInterface
    public void privacyOptions() {
        act.runOnUiThread(() -> UserMessagingPlatform.showPrivacyOptionsForm(act, formError -> { }));
    }
}
