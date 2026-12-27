package id.web.channeliyan.everwyn;

import android.app.Activity;
import android.webkit.WebView;

import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.gms.ads.rewarded.ServerSideVerificationOptions;

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

/**
 * Google Play Billing and AdMob reward ads for the game's shop. Nothing is given here: the page sends every purchase
 * token to the shop server, which asks Google whether it was paid, and AdMob tells the shop server itself when an ad was
 * watched to the end. This class only opens Google's screens and passes back what Google says.
 */
final class Store implements PurchasesUpdatedListener {
    private final Activity activity;
    private final WebView web;
    private BillingClient billing;
    private boolean ready;
    private RewardedAd ad;
    private boolean loading;
    private String waiting = "";
    private volatile boolean closed;

    Store(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
        if ("play".equals(BuildConfig.STORE)) {
            billing = BillingClient.newBuilder(activity).setListener(this).enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).build();
            connect(null);
        }
        MobileAds.initialize(activity, status -> load());
    }

    private void connect(Runnable then) {
        if (billing == null) return;
        if (ready) { if (then != null) then.run(); return; }
        billing.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult r) {
                ready = r.getResponseCode() == BillingClient.BillingResponseCode.OK;
                if (ready) { again(); if (then != null) then.run(); } else if (then != null) say("bought", "", "", false);
            }
            @Override public void onBillingServiceDisconnected() { ready = false; }
        });
    }

    /** Purchases that were paid but never confirmed, for example because the phone lost its connection. */
    private void again() {
        billing.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(), (r, list) -> {
            if (r.getResponseCode() != BillingClient.BillingResponseCode.OK) return;
            for (Purchase p : list) if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED && !p.isAcknowledged()) for (String id : p.getProducts()) say("bought", id, p.getPurchaseToken(), true);
        });
    }

    /** Opens Google Play's payment sheet for one product. account is a scrambled id, so the purchase stays with that account. */
    void buy(String product, String account) {
        if (billing == null) { say("bought", product, "", false); return; }
        connect(() -> {
            QueryProductDetailsParams q = QueryProductDetailsParams.newBuilder().setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder().setProductId(product).setProductType(BillingClient.ProductType.INAPP).build())).build();
            billing.queryProductDetailsAsync(q, (r, result) -> {
                List<ProductDetails> list = result.getProductDetailsList();
                if (r.getResponseCode() != BillingClient.BillingResponseCode.OK || list.isEmpty()) { say("bought", product, "", false); return; }
                BillingFlowParams f = BillingFlowParams.newBuilder().setProductDetailsParamsList(Collections.singletonList(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(list.get(0)).build())).setObfuscatedAccountId(account).build();
                activity.runOnUiThread(() -> billing.launchBillingFlow(activity, f));
            });
        });
    }

    @Override
    public void onPurchasesUpdated(BillingResult r, List<Purchase> list) {
        if (r.getResponseCode() == BillingClient.BillingResponseCode.OK && list != null) {
            for (Purchase p : list) if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) for (String id : p.getProducts()) say("bought", id, p.getPurchaseToken(), true);
        } else say("bought", "", "", false);
    }

    // ---------- reward ads ----------
    private void load() {
        if (closed || loading || ad != null) return; loading = true;
        activity.runOnUiThread(() -> RewardedAd.load(activity, BuildConfig.ADMOB_UNIT, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
            @Override public void onAdLoaded(RewardedAd a) { loading = false; ad = a; if (!waiting.isEmpty()) { String[] w = waiting.split("\\|", 2); waiting = ""; show(w[0], w[1]); } }
            @Override public void onAdFailedToLoad(LoadAdError e) { loading = false; ad = null; if (!waiting.isEmpty()) { String[] w = waiting.split("\\|", 2); waiting = ""; say("ad", w[0], "", false); } }
        }));
    }
    boolean adReady() { return ad != null; }
    /** Shows a reward ad. The account and the kind of reward travel with it to AdMob, which reports them to the shop server. */
    void show(String kind, String account) {
        activity.runOnUiThread(() -> {
            RewardedAd a = ad;
            if (a == null) { waiting = kind + "|" + account; load(); return; }
            ad = null; final boolean[] earned = { false };
            a.setServerSideVerificationOptions(new ServerSideVerificationOptions.Builder().setUserId(account).setCustomData(kind).build());
            a.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override public void onAdDismissedFullScreenContent() { say("ad", kind, "", earned[0]); load(); }
                @Override public void onAdFailedToShowFullScreenContent(AdError e) { say("ad", kind, "", false); load(); }
            });
            a.show(activity, reward -> earned[0] = true);
        });
    }

    /** Tells the page. window.__everwynShop.bought(product, token, ok) or .ad(kind, ok). */
    private void say(String what, String a, String b, boolean ok) {
        String js = "bought".equals(what) ? "window.__everwynShop&&__everwynShop.bought(" + JSONObject.quote(a) + "," + JSONObject.quote(b) + "," + ok + ")" : "window.__everwynShop&&__everwynShop.ad(" + JSONObject.quote(a) + "," + ok + ")";
        activity.runOnUiThread(() -> { if (!closed) web.evaluateJavascript(js, null); });
    }

    void close() { closed = true; ad = null; if (billing != null) billing.endConnection(); }
}
