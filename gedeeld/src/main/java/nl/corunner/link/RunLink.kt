package nl.corunner.link

import android.content.Context
import app.haaik.data.Link
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import nl.corunner.shared.WorkoutSummary
import org.json.JSONArray
import org.json.JSONObject

/**
 * Trainingen gaan over bluetooth van het horloge naar de gsm, met de Data Layer van Wear OS. Een pakket blijft klaarstaan tot
 * de gsm in de buurt is; de gsm wist het na ontvangst. Zo raakt er niets kwijt en hoeft het horloge niets te onthouden.
 */
object RunLink {
    const val TRAINING = "/training/"
    const val SCHEMA = "/schema"
    const val ASK = "/vraag/trainingen"

    /** Zo herkent de gsm het horloge waar Corunner op staat; zie res/values/wear.xml van het horloge. */
    private const val ON_WATCH = "corunner_horloge"
    private const val MAX_KNOWN = 4000

    suspend fun send(context: Context, w: WorkoutSummary) {
        val request = PutDataMapRequest.create(TRAINING + w.startEpochMs).apply {
            dataMap.putAsset("training", Asset.createFromBytes(Link.zip(w.toJson().toString())))
            // Zonder verschil met de vorige keer zou een nieuwe poging niets versturen.
            dataMap.putLong("tijd", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
    }

    /** De komende trainingen voor het horloge. Blijft staan; gelijke inhoud wordt niet opnieuw verstuurd. */
    suspend fun sendSchema(context: Context, text: String) {
        val request = PutDataMapRequest.create(SCHEMA).apply { dataMap.putString("schema", text) }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
    }

    fun schema(item: DataItem): String? = DataMapItem.fromDataItem(item).dataMap.getString("schema")

    /** Null als het pakket niet klopt. */
    suspend fun read(context: Context, item: DataItem): WorkoutSummary? {
        val text = Link.unzip(Link.open(context, item, "training") ?: return null)
        return WorkoutSummary.fromJson(JSONObject(text)).takeIf { item.uri.lastPathSegment == it.startEpochMs.toString() }
    }

    /** Vraagt het horloge om alles wat hier nog niet staat; [known] zijn ook de trainingen die je hier wiste. */
    suspend fun ask(context: Context, node: Node, known: Collection<Long>) =
        Link.send(context, node.id, ASK, JSONArray(known.sorted().takeLast(MAX_KNOWN)).toString().toByteArray())

    fun known(data: ByteArray): Set<Long> = JSONArray(String(data)).let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() }

    suspend fun watch(context: Context): Node? = Wearable.getCapabilityClient(context)
        .getCapability(ON_WATCH, CapabilityClient.FILTER_REACHABLE).await().nodes.let { n -> n.firstOrNull { it.isNearby } ?: n.firstOrNull() }
}
