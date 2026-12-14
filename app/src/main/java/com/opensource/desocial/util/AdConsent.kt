package com.opensource.desocial.util

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.concurrent.atomic.AtomicBoolean

object AdConsent {

    private val isMobileAdsInitialized = AtomicBoolean(false)

    fun canRequestAds(context: Context): Boolean {
        return UserMessagingPlatform.getConsentInformation(context.applicationContext).canRequestAds()
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean {
        val status = UserMessagingPlatform.getConsentInformation(context.applicationContext)
            .privacyOptionsRequirementStatus
        return status == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun initializeMobileAdsIfAllowed(context: Context) {
        val appContext = context.applicationContext
        if (!canRequestAds(appContext)) return
        if (isMobileAdsInitialized.compareAndSet(false, true)) {
            MobileAds.initialize(appContext)
        }
    }

    fun requestConsent(activity: Activity, onReady: () -> Unit = {}) {
        val appContext = activity.applicationContext
        val consentInfo = UserMessagingPlatform.getConsentInformation(appContext)
        val params = ConsentRequestParameters.Builder().build()

        consentInfo.requestConsentInfoUpdate(
            activity,
            params,
            {
                if (activity.isFinishing || activity.isDestroyed) return@requestConsentInfoUpdate
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    initializeMobileAdsIfAllowed(appContext)
                    onReady()
                }
            },
            {
                initializeMobileAdsIfAllowed(appContext)
                onReady()
            },
        )

        // Start MobileAds right away if consent was already granted in a previous session.
        initializeMobileAdsIfAllowed(appContext)
    }

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit = {}) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            onDismissed()
        }
    }
}
