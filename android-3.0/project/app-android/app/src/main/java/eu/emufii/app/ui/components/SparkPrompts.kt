package eu.emufii.app.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.emufii.app.R
import eu.emufii.app.network.ANIMATED_AVATAR_MAX_BYTES
import eu.emufii.app.network.ANIMATED_BANNER_MAX_BYTES
import eu.emufii.app.profile.ProfileStore
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.ServerProfile
import eu.emufii.app.profile.refusesGifs

const val KOFI_URL = "https://ko-fi.com/emufii"

enum class SparkReason { AVATAR_GIF, BANNER_GIF, FRAME }

fun openKofi(context: Context) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KOFI_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** The picture and banner pickers, shared by the profile popup and the settings: a GIF from a player who is not Spark+ asks first. */
class PictureFlow internal constructor() {
    internal var asking by mutableStateOf<Pair<SparkReason, Uri?>?>(null)
    internal var heavy by mutableStateOf<HeavyGif?>(null)
    internal var launchPhoto: () -> Unit = {}
    internal var launchBanner: () -> Unit = {}

    fun pickPhoto() = launchPhoto()

    fun pickBanner() = launchBanner()

    fun explain(reason: SparkReason) {
        asking = reason to null
    }
}

@Composable
fun rememberPictureFlow(
    profileStore: ProfileStore,
    onPhoto: (String?) -> Unit = {},
    onBanner: (String?) -> Unit = {},
): PictureFlow {
    val context = LocalContext.current
    val flow = remember { PictureFlow() }
    val photoResult by rememberUpdatedState(onPhoto)
    val bannerResult by rememberUpdatedState(onBanner)
    val sync = remember { ProfileSync.get(context) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val gif = profileStore.pickedGif(uri)
        if (sync.server.value.refusesGifs && gif) flow.asking = SparkReason.AVATAR_GIF to uri
        else if (gif && profileStore.pickedSize(uri) > ANIMATED_AVATAR_MAX_BYTES) flow.heavy = HeavyGif(SparkReason.AVATAR_GIF, uri, profileStore.pickedSize(uri))
        else photoResult(profileStore.setAvatar(uri).exceptionOrNull()?.message)
    }
    val bannerPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val gif = profileStore.pickedGif(uri)
        if (sync.server.value.refusesGifs && gif) flow.asking = SparkReason.BANNER_GIF to uri
        else if (gif && profileStore.pickedSize(uri) > ANIMATED_BANNER_MAX_BYTES) flow.heavy = HeavyGif(SparkReason.BANNER_GIF, uri, profileStore.pickedSize(uri))
        else bannerResult(profileStore.setBanner(uri).exceptionOrNull()?.message)
    }
    flow.launchPhoto = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    flow.launchBanner = { bannerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val asking = flow.asking
    Leaving(asking) { (reason, uri) ->
        SparkDialog(
            reason = reason,
            onStill = uri?.let {
                {
                    flow.asking = null
                    when (reason) {
                        SparkReason.AVATAR_GIF -> photoResult(profileStore.setAvatar(it, stillOnly = true).exceptionOrNull()?.message)
                        else -> bannerResult(profileStore.setBanner(it, stillOnly = true).exceptionOrNull()?.message)
                    }
                }
            },
            onDismiss = { flow.asking = null },
        )
    }
    Leaving(flow.heavy) { heavy ->
        HeavyGifDialog(
            heavy = heavy,
            onOther = {
                flow.heavy = null
                if (heavy.reason == SparkReason.AVATAR_GIF) flow.pickPhoto() else flow.pickBanner()
            },
            onKeep = {
                flow.heavy = null
                when (heavy.reason) {
                    SparkReason.AVATAR_GIF -> photoResult(profileStore.setAvatar(heavy.uri).exceptionOrNull()?.message)
                    else -> bannerResult(profileStore.setBanner(heavy.uri).exceptionOrNull()?.message)
                }
            },
            onDismiss = { flow.heavy = null },
        )
    }
    return flow
}

internal data class HeavyGif(val reason: SparkReason, val uri: Uri, val bytes: Long)

/** A GIF over the coordinator's limit is never dropped silently: the player hears what the others will see. */
@Composable
private fun HeavyGifDialog(heavy: HeavyGif, onOther: () -> Unit, onKeep: () -> Unit, onDismiss: () -> Unit) {
    val avatar = heavy.reason == SparkReason.AVATAR_GIF
    val limit = if (avatar) ANIMATED_AVATAR_MAX_BYTES.toLong() else ANIMATED_BANNER_MAX_BYTES.toLong()
    PadDialog(
        title = stringResource(R.string.gif_heavy_title),
        onDismiss = onDismiss,
        actions = {
            GhostButton(label = stringResource(R.string.gif_heavy_keep), onClick = onKeep)
            PrimaryButton(label = stringResource(R.string.gif_heavy_other), onClick = onOther)
        }
    ) {
        PadDialogText(
            stringResource(
                if (avatar) R.string.gif_heavy_avatar else R.string.gif_heavy_banner,
                megabytes(heavy.bytes),
                megabytes(limit),
            )
        )
    }
}

@Composable
private fun megabytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    val shown = if (mb >= 10 || mb == Math.floor(mb)) "%.0f".format(mb) else "%.1f".format(mb)
    return stringResource(R.string.size_megabytes, shown)
}

/** What Spark+ is, the Ko-fi link, and for a GIF its first frame instead: never a button that does nothing. */
@Composable
fun SparkDialog(reason: SparkReason, onStill: (() -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val server by remember { ProfileSync.get(context) }.server.collectAsStateWithLifecycle()
    val me = (server as? ServerProfile.Known)?.me
    PadDialog(
        title = stringResource(R.string.spark_title),
        onDismiss = onDismiss,
        actions = {
            GhostButton(label = stringResource(R.string.spark_close), onClick = onDismiss)
            if (onStill != null) GhostButton(label = stringResource(R.string.spark_use_still), onClick = onStill)
            PrimaryButton(label = stringResource(R.string.spark_kofi), onClick = { openKofi(context) })
        }
    ) {
        androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            PadDialogText(
                stringResource(
                    when (reason) {
                        SparkReason.AVATAR_GIF -> R.string.spark_why_avatar
                        SparkReason.BANNER_GIF -> R.string.spark_why_banner
                        SparkReason.FRAME -> R.string.spark_why_frame
                    }
                )
            )
            PadDialogText(
                stringResource(
                    when {
                        me?.relink == true -> R.string.spark_how_relink
                        me?.account == true -> R.string.spark_how_linked
                        else -> R.string.spark_how_discord
                    }
                )
            )
        }
    }
}

