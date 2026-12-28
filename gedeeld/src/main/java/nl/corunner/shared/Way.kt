package nl.corunner.shared

import app.haaik.core.Cue
import app.haaik.core.CueType
import app.haaik.core.Geo
import app.haaik.core.Line

/** Een pijl die op elk scherm bestaat. */
val Cue.arrow: String
    get() = when (type) {
        CueType.LEFT, CueType.SHARP_LEFT -> "↰"
        CueType.RIGHT, CueType.SHARP_RIGHT -> "↱"
        CueType.BACK -> "↶"
        else -> turn?.let { if (it < -30) "↰" else if (it > 30) "↱" else "↑" } ?: "↑"
    }

/** Bepaalt of het horloge twee keer (links) of drie keer (rechts) trilt. */
val Cue.isLeft get() = type == CueType.LEFT || type == CueType.SHARP_LEFT || type != CueType.RIGHT && type != CueType.SHARP_RIGHT && (turn ?: 0f) < 0

/** De looprichting uit de laatste punten, over minstens [far] meter zodat de ruis van de gps er niet toe doet. */
fun course(points: List<DoubleArray>, far: Double = 12.0): Float? {
    val now = points.lastOrNull() ?: return null
    var i = points.size - 2
    while (i >= 0 && i > points.size - 40) {
        val p = points[i--]
        if (Geo.distance(p[0], p[1], now[0], now[1]) >= far) return Geo.bearing(p[0], p[1], now[0], now[1]).toFloat()
    }
    return null
}

/** Het stuk van de lijn tussen twee afstanden vanaf het begin. */
fun Line.part(from: Double, to: Double): Line {
    val inside = (0 until size).filter { cum[it] > from && cum[it] < to }.map { lat[it] to lon[it] }
    val points = listOf(at(from)) + inside + at(to)
    return Line(DoubleArray(points.size) { points[it].first }, DoubleArray(points.size) { points[it].second })
}
