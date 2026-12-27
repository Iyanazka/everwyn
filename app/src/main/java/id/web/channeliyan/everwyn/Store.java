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

import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

/**
 * Google Play Billing for the game's shop. There are no ads. Nothing is given here: the page sends every purchase token to
 * the shop server, which asks Google whether it was paid. This class only opens Google's screens and passes back what Google says.
 */
final class Store implements PurchasesUpdatedListener {
    private final Activity activity;
    private final WebView web;
    private BillingClient billing;
    private boolean ready;
    private volatile boolean closed;

    Store(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
        if ("play".equals(BuildConfig.STORE)) {
            billing = BillingClient.newBuilder(activity).setListener(this).enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()).build();
            connect(null);
        }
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

    /** Tells the page. window.__everwynShop.bought(product, token, ok). */
    private void say(String what, String a, String b, boolean ok) {
        String js = "window.__everwynShop&&__everwynShop.bought(" + JSONObject.quote(a) + "," + JSONObject.quote(b) + "," + ok + ")";
        activity.runOnUiThread(() -> { if (!closed) web.evaluateJavascript(js, null); });
    }

    void close() { closed = true; if (billing != null) billing.endConnection(); }
}
