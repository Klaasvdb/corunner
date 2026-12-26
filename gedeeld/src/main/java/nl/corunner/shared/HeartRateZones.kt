package nl.corunner.shared

/** Vijf zones als percentage van de maximale hartslag. Zone 0 = onder zone 1. */
object HeartRateZones {
    private val lowerBounds = listOf(0.5, 0.6, 0.7, 0.8, 0.9)
    val names = listOf("Herstel", "Basis", "Aeroob", "Drempel", "Max")

    fun zoneFor(hr: Int, maxHr: Int): Int = lowerBounds.indexOfLast { hr.toDouble() / maxHr >= it } + 1

    fun lowerBpm(zone: Int, maxHr: Int): Int = (lowerBounds[zone - 1] * maxHr).toInt()
}
