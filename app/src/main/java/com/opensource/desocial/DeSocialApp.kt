package com.opensource.desocial

import android.app.Application
import com.opensource.desocial.data.TrustedClock
import com.opensource.desocial.util.AdConsent

class DeSocialApp : Application() {

    override fun onCreate() {
        super.onCreate()
        TrustedClock.syncAsync(this)
        AdConsent.initializeMobileAdsIfAllowed(this)
    }
}
