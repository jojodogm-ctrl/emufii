package eu.emufii.app.ui.screens.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.ImageWork
import eu.emufii.app.artwork.ArtworkStore
import eu.emufii.app.artwork.artworkResult
import eu.emufii.app.library.Rom
import eu.emufii.app.ui.components.rememberSkeletonSheen
import eu.emufii.app.ui.components.skeletonStage
import eu.emufii.app.ui.nav.navTarget
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The spine of the game's case, lying on its side: the one the case wears on its own, a scan or one made in the
 * style of its box, then the player's when they brought one, then the cell that brings one. A on the first goes back
 * to it.
 */
@Composable
internal fun SpineTab(rom: Rom, enabled: Boolean) {
    val context = LocalContext.current
    val revision by ArtworkStore.revision.collectAsStateWithLifecycle()
    val store = remember(context) { ArtworkStore(context.applicationContext) }
    val own = remember(rom, revision) { store.spineFor(rom) }
    val auto by produceState<Bitmap?>(null, rom, revision) {
        value = artworkResult { lyingSpine(context, rom, automatic = true) }.getOrNull()
    }
    val mine by produceState<Bitmap?>(null, rom, own) {
        value = if (own == null) null else artworkResult { lyingSpine(context, rom, automatic = false) }.getOrNull()
    }
    val scope = rememberCoroutineScope()
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { importSpine(context, rom, uri) }
    }

    val owner = remember { StudioGrid() }
    owner.columns = 1
    owner.count = if (own == null) 2 else 3
    owner.perPage = owner.count
    LaunchedEffect(owner.count) { if (owner.selected >= owner.count) owner.selected = owner.count - 1 }
    owner.onActivate = {
        when (owner.selected) {
            0 -> if (own != null) store.clearSpine(rom)
            owner.count - 1 -> upload.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    val sheen = rememberSkeletonSheen()
    Column(
        Modifier
            .fillMaxWidth()
            .skeletonStage(sheen)
            .navTarget(owner = owner, preferred = true, enabled = enabled, shape = RoundedCornerShape(PopupTokens.itemCorner), ringWidth = 3.dp, ringMax = 6.dp),
        verticalArrangement = Arrangement.spacedBy(CELL_GAP)
    ) {
        for (i in 0 until owner.count) {
            val last = i == owner.count - 1
            Box(Modifier.fillMaxWidth().aspectRatio(SPINE_CELL)) {
                Cell(
                    index = i,
                    owner = owner,
                    sheen = sheen,
                    model = when {
                        i == 0 -> auto
                        last -> null
                        else -> mine
                    },
                    logoOver = null,
                    fit = true,
                    auto = i == 0,
                    upload = last,
                    inService = if (i == 0) own == null else !last,
                    onTap = {
                        owner.selected = i
                        owner.onActivate()
                    }
                )
            }
        }
    }
}

/** Head to the left, so that its lines read as on a page. */
private suspend fun lyingSpine(context: Context, rom: Rom, automatic: Boolean): Bitmap? = withContext(ImageWork) {
    shelfSpineThumbnail(context, rom, FACE_PX, automatic)?.let {
        Bitmap.createBitmap(it, 0, 0, it.width, it.height, Matrix().apply { postRotate(-90f) }, true)
    }
}

// Three rows this flat stand as high as the cover grid's two.
private const val SPINE_CELL = 8f
