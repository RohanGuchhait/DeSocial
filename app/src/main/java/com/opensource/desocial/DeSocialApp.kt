package com.opensource.desocial

import android.app.Application
import com.opensource.desocial.data.TrustedClock
import com.opensource.desocial.util.AdConsent
import com.opensource.desocial.util.PremiumBilling
import com.opensource.desocial.util.ShortcutHelper

class DeSocialApp : Application() {

    override fun onCreate() {
        super.onCreate()
        TrustedClock.syncAsync(this)
        AdConsent.initializeMobileAdsIfAllowed(this)
        PremiumBilling.init(this)
        ShortcutHelper.updatePinnedShortcuts(this)
    }
}
