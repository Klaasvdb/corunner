package nl.corunner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import nl.corunner.media.MusicController
import nl.corunner.media.NowPlaying

@Composable
fun MusicPage() {
    val context = LocalContext.current
    val music = remember { MusicController(context) }
    var playing by remember { mutableStateOf<NowPlaying?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            playing = music.nowPlaying()
            delay(1500)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val song = playing?.takeIf { it.title.isNotBlank() }
        if (song != null) {
            Text(song.title, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                song.artist,
                color = Color.LightGray,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text("Muziek", style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ music.previous() }, Modifier.size(44.dp)) { Text("⏮", fontSize = 18.sp) }
            FilledIconButton(
                { music.playPause() },
                Modifier.size(56.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = SpotifyColor),
            ) { Text(if (playing?.playing == true) "❚❚" else "▶", fontSize = 18.sp) }
            FilledTonalIconButton({ music.next() }, Modifier.size(44.dp)) { Text("⏭", fontSize = 18.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ music.volumeDown() }, Modifier.size(36.dp)) { Text("−") }
            Text("Volume", style = MaterialTheme.typography.bodySmall)
            FilledTonalIconButton({ music.volumeUp() }, Modifier.size(36.dp)) { Text("+") }
        }
        if (song == null) {
            Button(
                onClick = { music.openSpotify() },
                modifier = Modifier.fillMaxWidth(0.8f),
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyColor),
            ) { CenteredLabel("Open Spotify") }
        }
    }
}
