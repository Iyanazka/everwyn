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
                if (ready) { again(); if (then != null) then.run(); } else if (then != null) trouble("", r.getResponseCode());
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
        if (billing == null) { trouble(product, BillingClient.BillingResponseCode.BILLING_UNAVAILABLE); return; }
        connect(() -> {
            QueryProductDetailsParams q = QueryProductDetailsParams.newBuilder().setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder().setProductId(product).setProductType(BillingClient.ProductType.INAPP).build())).build();
            billing.queryProductDetailsAsync(q, (r, result) -> {
                List<ProductDetails> list = result.getProductDetailsList();
                if (r.getResponseCode() != BillingClient.BillingResponseCode.OK || list.isEmpty()) { trouble(product, r.getResponseCode() == BillingClient.BillingResponseCode.OK ? BillingClient.BillingResponseCode.ITEM_UNAVAILABLE : r.getResponseCode()); return; }
                BillingFlowParams f = BillingFlowParams.newBuilder().setProductDetailsParamsList(Collections.singletonList(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(list.get(0)).build())).setObfuscatedAccountId(account).build();
                activity.runOnUiThread(() -> { if (closed) return; BillingResult x = billing.launchBillingFlow(activity, f); if (x.getResponseCode() != BillingClient.BillingResponseCode.OK) trouble(product, x.getResponseCode()); });
            });
        });
    }

    @Override
    public void onPurchasesUpdated(BillingResult r, List<Purchase> list) {
        if (r.getResponseCode() == BillingClient.BillingResponseCode.OK && list != null) {
            for (Purchase p : list) if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) for (String id : p.getProducts()) say("bought", id, p.getPurchaseToken(), true);
            else if (p.getPurchaseState() == Purchase.PurchaseState.PENDING) word(p.getProducts().isEmpty() ? "" : p.getProducts().get(0), "pending");
        } else trouble("", r.getResponseCode());
    }

    /** Says why a purchase did not happen. "Cancelled" for everything left players and the makers in the dark. */
    private void trouble(String product, int code) {
        if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) again();
        word(product, code == BillingClient.BillingResponseCode.USER_CANCELED ? "cancel" : code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ? "owned" : code == BillingClient.BillingResponseCode.ITEM_UNAVAILABLE ? "item"
            : code == BillingClient.BillingResponseCode.BILLING_UNAVAILABLE ? "billing" : code == BillingClient.BillingResponseCode.DEVELOPER_ERROR || code == BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED ? "test"
            : code == BillingClient.BillingResponseCode.SERVICE_DISCONNECTED || code == BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE || code == BillingClient.BillingResponseCode.NETWORK_ERROR ? "offline" : "other");
    }
    private void word(String product, String w) { script("window.__everwynShop&&__everwynShop.trouble&&__everwynShop.trouble(" + JSONObject.quote(product) + "," + JSONObject.quote(w) + ")"); }

    /** Google's own prices, twenty products at a time. */
    void prices(String ids) {
        if (billing == null) return;
        java.util.ArrayList<String> l = new java.util.ArrayList<>(); for (String s : ids.split(",")) if (s.matches("[a-z0-9_.]{1,60}")) l.add(s);
        JSONObject all = new JSONObject(); activity.runOnUiThread(() -> { if (ready) prices(l, 0, all); else connect(() -> prices(l, 0, all)); });
    }
    private void prices(List<String> l, int from, JSONObject all) {
        if (from >= l.size() || closed) { if (all.length() > 0) script("window.__everwynShop&&__everwynShop.prices&&__everwynShop.prices(" + all + ")"); return; }
        java.util.ArrayList<QueryProductDetailsParams.Product> q = new java.util.ArrayList<>();
        for (String s : l.subList(from, Math.min(l.size(), from + 20))) q.add(QueryProductDetailsParams.Product.newBuilder().setProductId(s).setProductType(BillingClient.ProductType.INAPP).build());
        billing.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(q).build(), (r, result) -> {
            if (r.getResponseCode() == BillingClient.BillingResponseCode.OK) for (ProductDetails d : result.getProductDetailsList()) { ProductDetails.OneTimePurchaseOfferDetails o = d.getOneTimePurchaseOfferDetails(); if (o != null) try { all.put(d.getProductId(), o.getFormattedPrice()); } catch (org.json.JSONException ignored) { /* a name is never null */ } }
            activity.runOnUiThread(() -> prices(l, from + 20, all));
        });
    }
    private void script(String js) { activity.runOnUiThread(() -> { if (!closed) web.evaluateJavascript(js, null); }); }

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
