package de.networkxxiii.fernseher.core.data

/**
 * The device as the account page lists it, maker and model: "Pixel 8", or with the maker where the
 * model doesn't say ("Sony BRAVIA 4K"). The phone sends it at sign-in, the TV when it pairs.
 */
fun deviceLabel(): String {
    val model = android.os.Build.MODEL.orEmpty().trim()
    val maker = android.os.Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.titlecase() }
    return (if (maker.isEmpty() || model.startsWith(maker, ignoreCase = true)) model else "$maker $model").ifEmpty { "Android" }.take(60)
}
