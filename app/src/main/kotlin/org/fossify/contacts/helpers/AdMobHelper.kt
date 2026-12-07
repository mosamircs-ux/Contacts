package org.fossify.contacts.helpers

import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import org.fossify.contacts.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

object AdMobHelper {
    private const val TAG = "AdMobHelper"
    private val isMobileAdsStarted = AtomicBoolean(false)
    private val isBannerLoaded = AtomicBoolean(false)

    fun requestConsentAndLoadBanner(
        activity: Activity,
        container: FrameLayout,
        onAdViewCreated: (AdView) -> Unit
    ) {
        val adUnitId = BuildConfig.ADMOB_BANNER_AD_UNIT_ID
        if (adUnitId.isBlank() || activity.isFinishing || activity.isDestroyed) {
            container.visibility = View.GONE
            return
        }

        val consentInformation = UserMessagingPlatform.getConsentInformation(activity)
        val hasLoadedImmediately = AtomicBoolean(false)

        if (consentInformation.canRequestAds()) {
            hasLoadedImmediately.set(true)
            initializeMobileAds(activity)
            attachAndLoadBanner(activity, container, adUnitId, onAdViewCreated)
        }

        val params = ConsentRequestParameters.Builder()
            .setTagForUnderAgeOfConsent(false)
            .build()

        consentInformation.requestConsentInfoUpdate(
            activity,
            params,
            {
                if (activity.isFinishing || activity.isDestroyed) return@requestConsentInfoUpdate
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) {
                        Log.w(TAG, "UMP consent form error: ${formError.message}")
                    }
                    if (activity.isFinishing || activity.isDestroyed) return@loadAndShowConsentFormIfRequired
                    if (consentInformation.canRequestAds() && !hasLoadedImmediately.getAndSet(true)) {
                        initializeMobileAds(activity)
                        attachAndLoadBanner(activity, container, adUnitId, onAdViewCreated)
                    }
                }
            },
            { requestConsentError ->
                Log.w(TAG, "UMP consent info update failed: ${requestConsentError.message}")
                if (!activity.isFinishing && !activity.isDestroyed &&
                    consentInformation.canRequestAds() && !hasLoadedImmediately.getAndSet(true)
                ) {
                    initializeMobileAds(activity)
                    attachAndLoadBanner(activity, container, adUnitId, onAdViewCreated)
                }
            }
        )
    }

    private fun initializeMobileAds(context: Context) {
        if (isMobileAdsStarted.compareAndSet(false, true)) {
            Log.i(TAG, "Initializing MobileAds (testMode=${BuildConfig.USING_TEST_ADS})")
            val appContext = context.applicationContext
            thread(start = true, name = "admob-init") {
                try {
                    MobileAds.initialize(appContext) {}
                } catch (e: Exception) {
                    Log.w(TAG, "MobileAds initialization failed: ${e.message}")
                    isMobileAdsStarted.set(false)
                }
            }
        }
    }

    private fun attachAndLoadBanner(
        activity: Activity,
        container: FrameLayout,
        adUnitId: String,
        onAdViewCreated: (AdView) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val adView = AdView(activity).apply {
            this.adUnitId = adUnitId
            setAdSize(getAdaptiveBannerSize(activity, container))
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    isBannerLoaded.set(true)
                    container.visibility = View.VISIBLE
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(TAG, "Banner failed to load (${adError.code}): ${adError.message}")
                    container.visibility = View.GONE
                }
            }
        }

        container.removeAllViews()
        container.addView(
            adView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        onAdViewCreated(adView)
        adView.loadAd(AdRequest.Builder().build())
    }

    private fun getAdaptiveBannerSize(activity: Activity, container: FrameLayout): AdSize {
        val density = activity.resources.displayMetrics.density
        val adWidthPixels = if (container.width > 0) {
            container.width.toFloat()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.windowManager.currentWindowMetrics.bounds.width().toFloat()
        } else {
            activity.resources.displayMetrics.widthPixels.toFloat()
        }
        val adWidthDp = (adWidthPixels / density).toInt().coerceAtLeast(320)
        return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, adWidthDp)
    }
}
