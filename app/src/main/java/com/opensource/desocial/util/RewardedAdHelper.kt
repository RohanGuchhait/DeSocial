package com.opensource.desocial.util

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.opensource.desocial.BuildConfig

class RewardedAdHelper(context: Context) {

    private val appContext = context.applicationContext
    private var rewardedAd: RewardedAd? = null
    private var isLoading = false
    private var pendingOnLoaded: ((RewardedAd) -> Unit)? = null
    private var pendingOnFailed: (() -> Unit)? = null

    fun preload() {
        if (!AdConsent.canRequestAds(appContext)) return
        if (rewardedAd != null || isLoading) return
        AdConsent.initializeMobileAdsIfAllowed(appContext)
        startLoad()
    }

    fun show(
        activity: Activity,
        onLoadingChanged: (Boolean) -> Unit,
        onRewardEarned: () -> Unit,
        onFailed: () -> Unit
    ) {
        if (!AdConsent.canRequestAds(appContext)) {
            onFailed()
            return
        }
        AdConsent.initializeMobileAdsIfAllowed(appContext)
        val readyAd = rewardedAd
        if (readyAd != null) {
            presentAd(activity, readyAd, onRewardEarned, onFailed)
            return
        }

        onLoadingChanged(true)
        pendingOnLoaded = { ad ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                onLoadingChanged(false)
                presentAd(activity, ad, onRewardEarned, onFailed)
            }
        }
        pendingOnFailed = {
            if (!activity.isFinishing && !activity.isDestroyed) {
                onLoadingChanged(false)
                onFailed()
            }
        }

        if (!isLoading) {
            startLoad()
        }
    }

    fun clear() {
        pendingOnLoaded = null
        pendingOnFailed = null
    }

    private fun startLoad() {
        isLoading = true

        val request = AdRequest.Builder().build()
        RewardedAd.load(
            appContext,
            BuildConfig.REWARDED_AD_UNIT_ID,
            request,
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    isLoading = false
                    rewardedAd = ad
                    val callback = pendingOnLoaded
                    pendingOnLoaded = null
                    pendingOnFailed = null
                    callback?.invoke(ad)
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    isLoading = false
                    rewardedAd = null
                    val callback = pendingOnFailed
                    pendingOnLoaded = null
                    pendingOnFailed = null
                    callback?.invoke()
                }
            }
        )
    }

    private fun presentAd(
        activity: Activity,
        ad: RewardedAd,
        onRewardEarned: () -> Unit,
        onFailed: () -> Unit
    ) {
        rewardedAd = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preload()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                preload()
                onFailed()
            }
        }
        ad.show(activity) {
            onRewardEarned()
        }
    }
}
