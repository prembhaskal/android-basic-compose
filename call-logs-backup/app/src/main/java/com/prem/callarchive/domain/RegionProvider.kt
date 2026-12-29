package com.prem.callarchive.domain

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale

/** SIM ISO country → network ISO country → device locale country → "US". */
fun resolveRegion(context: Context): String {
    val telephony =
        context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    val candidates = listOf(
        runCatching { telephony?.simCountryIso }.getOrNull(),
        runCatching { telephony?.networkCountryIso }.getOrNull(),
        Locale.getDefault().country.takeIf { it.isNotBlank() }
    )
    return candidates.firstOrNull { !it.isNullOrBlank() }?.uppercase() ?: "US"
}
