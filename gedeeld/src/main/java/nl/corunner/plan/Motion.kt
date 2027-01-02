package nl.corunner.plan

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class Pt(val x: Double, val y: Double) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(f: Double) = Pt(x * f, y * f)
    val length get() = hypot(x, y)
}

/** Een arm en een been: heup, knie, enkel, hiel en teen, en schouder, elleboog en hand. */
class Side(val hip: Pt, val knee: Pt, val ankle: Pt, val heel: Pt, val toe: Pt, val shoulder: Pt, val elbow: Pt, val hand: Pt)

/** Het hele figuurtje op een moment. De maten zijn ongeveer procenten van je lengte; de grond is y = 0 en y wijst omhoog. */
class Pose(val hip: Pt, val shoulder: Pt, val head: Pt, val left: Side, val right: Side)

/**
 * Een bewegend figuurtje bij een oefening. De beweging zelf staat bij de oefening, niet in de app; zie docs/SCHEMA.md voor
 * de opmaak. Tussen de houdingen in rekent de app, en knieën en ellebogen volgen vanzelf uit heup, voet en hand.
 */
class Motion private constructor(private val o: JSONObject) {
    private class Limb(val foot: Pt, val turn: Double, val hand: Pt, val knee: Pt?)
    private class Key(val at: Double, val hip: Pt, val lean: Double, val torso: Double, val left: Limb, val right: Limb)

    /** Een getal door de tijd; [shift] is wat erbij komt per ronde. */
    private inner class Track(val shift: Double, val v: DoubleArray) {
        private fun value(i: Int) = v[i.mod(v.size)] + shift * i.floorDiv(v.size)
        private fun slope(i: Int) = (value(i + 1) - value(i)) / (time(i + 1) - time(i))

        /** Monotoon: wat in twee houdingen stilstaat, zoals een voet op de grond, blijft ook ertussen stil. */
        private fun tangent(i: Int): Double {
            val a = slope(i - 1)
            val b = slope(i)
            if (a * b <= 0) return 0.0
            val h0 = time(i) - time(i - 1)
            val h1 = time(i + 1) - time(i)
            return 3 * (h0 + h1) / ((2 * h1 + h0) / a + (h1 + 2 * h0) / b)
        }

        fun at(i: Int, u: Double): Double {
            val h = time(i + 1) - time(i)
            val x = (u - time(i)) / h
            val x2 = x * x
            val x3 = x2 * x
            return (2 * x3 - 3 * x2 + 1) * value(i) + (x3 - 2 * x2 + x) * h * tangent(i) + (3 * x2 - 2 * x3) * value(i + 1) + (x3 - x2) * h * tangent(i + 1)
        }
    }

    private inner class LimbTracks(side: (Key) -> Limb, val held: Boolean) {
        val x = Track(ahead, each { side(it).foot.x })
        val y = Track(0.0, each { side(it).foot.y })
        val turn = Track(0.0, each { side(it).turn })
        val handX = Track(if (held) ahead else 0.0, each { side(it).hand.x })
        val handY = Track(0.0, each { side(it).hand.y })
        val knee = if (keys.all { side(it).knee != null }) Track(ahead, each { side(it).knee!!.x }) to Track(0.0, each { side(it).knee!!.y }) else null
    }

    val seconds = o.getDouble("duur")

    /** Hoe ver het figuurtje per ronde vooruitgaat; 0 is ter plaatse. */
    val ahead = o.optDouble("vooruit", 0.0)

    /** Breedte van de schouders als je het figuurtje van voren ziet; 0 is van opzij. */
    val wide = o.optDouble("breed", 0.0)
    val sameLegs = o.optBoolean("gelijk")
    val blocks = lists("blok", 4)
    val poles = lists("lijn", 4)

    /** Links, onderaan, breedte en hoogte van wat je ziet. */
    val frame = o.optJSONArray("kader")?.let { numbers(it, 4) } ?: doubleArrayOf(-60.0, -8.0, 120.0, 122.0)
    val weightLeft = o.optString("gewicht") == "l"
    val weightRight = o.optString("gewicht") == "r"

    /** Waar de rekker zit: 0 is aan de heup, 1 aan de knie. */
    val band = if (o.has("rekker")) o.getDouble("rekker").also { require(it in 0.0..1.0) } else null

    private val keys: List<Key> = read()
    private val hipX = Track(ahead, each { it.hip.x })
    private val hipY = Track(0.0, each { it.hip.y })
    private val lean = Track(0.0, each { it.lean })
    private val torso = Track(0.0, each { it.torso })
    private val left = LimbTracks({ it.left }, 'l' in o.optString("vast"))
    private val right = LimbTracks({ it.right }, 'r' in o.optString("vast"))

    private fun each(f: (Key) -> Double) = DoubleArray(keys.size) { f(keys[it]) }
    private fun time(i: Int) = keys[i.mod(keys.size)].at + i.floorDiv(keys.size)
    private fun numbers(a: JSONArray, n: Int) = DoubleArray(n) { a.getDouble(it).also { v -> require(v in -1000.0..1000.0) } }
    private fun lists(name: String, n: Int) = o.optJSONArray(name)?.let { a -> List(a.length()) { numbers(a.getJSONArray(it), n) } }.orEmpty()

    private fun read(): List<Key> {
        val a = o.getJSONArray("beelden")
        val mirror = o.optBoolean("spiegel")
        fun point(k: JSONObject, name: String) = numbers(k.getJSONArray(name), 2).let { Pt(it[0], it[1]) }
        val first = List(a.length()) { i ->
            val k = a.getJSONObject(i)
            fun limb(s: String) = Limb(point(k, "v$s"), k.optDouble("t$s", 0.0), point(k, "h$s"), if (k.has("k$s")) point(k, "k$s") else null)
            Key(k.getDouble("op") * if (mirror) 0.5 else 1.0, point(k, "heup"), k.optDouble("romp", 0.0), k.optDouble("romplengte", TORSO), limb("l"), limb("r"))
        }
        // Lopen is twee keer hetzelfde met links en rechts verwisseld.
        val step = Pt(ahead / 2, 0.0)
        fun Limb.next() = Limb(foot + step, turn, hand, knee?.plus(step))
        val all = if (mirror) first + first.map { Key(it.at + 0.5, it.hip + step, it.lean, it.torso, it.right.next(), it.left.next()) } else first
        require(seconds in 0.3..60.0 && ahead in 0.0..1000.0 && frame[2] >= 10 && frame[3] >= 10)
        require(all.size in 2..60 && all.first().at >= 0 && all.last().at < 1 && all.zipWithNext().all { (p, q) -> q.at - p.at > 0.001 })
        return all
    }

    /** [round]: hoeveel rondes er voorbij zijn, bv. 2,25. */
    fun at(round: Double): Pose {
        val u = round - floor(round)
        val i = (keys.indexOfLast { it.at <= u })
        val angle = lean.at(i, u) * PI / 180
        val up = Pt(sin(angle), cos(angle))
        val hip = Pt(hipX.at(i, u), hipY.at(i, u))
        val neck = hip + up * torso.at(i, u)
        fun side(t: LimbTracks, out: Double): Side {
            val off = Pt(up.y, -up.x) * (out * wide / 2)
            val from = hip + off * 0.6
            val shoulder = neck + off
            val goal = Pt(t.x.at(i, u), t.y.at(i, u))
            val (knee, ankle) = t.knee?.let { (x, y) -> Pt(x.at(i, u), y.at(i, u)) to goal } ?: bend(from, goal, THIGH, SHIN, 1)
            val reach = Pt(t.handX.at(i, u), t.handY.at(i, u)).let { if (t.held) it else shoulder + it }
            val (elbow, hand) = bend(shoulder, reach, UPPER, FORE, if (wide > 0 && out > 0) 1 else -1)
            val turn = t.turn.at(i, u) * PI / 180
            val sole = if (wide > 0 && cos(turn) < 0) 2.5 else -2.5
            fun foot(x: Double) = ankle + Pt(x * cos(turn) - sole * sin(turn), x * sin(turn) + sole * cos(turn))
            return Side(from, knee, ankle, foot(-2.0), foot(9.0), shoulder, elbow, hand)
        }
        return Pose(hip, neck, neck + up * 13.0, side(left, -1.0), side(right, 1.0))
    }

    /** Het gewricht tussen twee botten, en waar het uiteinde echt komt als het doel te ver ligt. */
    private fun bend(a: Pt, b: Pt, first: Double, second: Double, way: Int): Pair<Pt, Pt> {
        val d = (b - a).length.coerceAtLeast(1e-6)
        val dir = (b - a) * (1 / d)
        val c = d.coerceIn(kotlin.math.abs(first - second) + 0.01, first + second - 0.01)
        val along = (c * c + first * first - second * second) / (2 * c)
        val out = sqrt((first * first - along * along).coerceAtLeast(0.0)) * way
        return a + dir * along + Pt(-dir.y, dir.x) * out to a + dir * c
    }

    companion object {
        const val THIGH = 25.0
        const val SHIN = 24.0
        const val UPPER = 16.0
        const val FORE = 15.0
        private const val TORSO = 30.0

        /** Null als de beweging ontbreekt of niet klopt: dan staat de oefening er gewoon zonder figuurtje. */
        fun of(text: String?): Motion? = text?.let { runCatching { Motion(JSONObject(it)) }.getOrNull() }
    }
}
