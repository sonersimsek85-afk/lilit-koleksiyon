@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")
package com.btcozum.btvault

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class PlatformlarPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(NetflixPlatform())
        registerMainAPI(ExxenPlatform())
        registerMainAPI(DisneyPlusPlatform())
        registerMainAPI(PrimeVideoPlatform())
        registerMainAPI(HboMaxPlatform())
        registerMainAPI(AppleTvPlatform())
        registerMainAPI(TodPlatform())
        registerMainAPI(GainPlatform())
        registerMainAPI(TabiiPlatform())
        registerMainAPI(BlutvPlatform())
        registerMainAPI(HuluPlatform())
    }
}
