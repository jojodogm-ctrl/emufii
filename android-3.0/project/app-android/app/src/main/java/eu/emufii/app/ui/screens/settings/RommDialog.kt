package eu.emufii.app.ui.screens.settings

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import eu.emufii.app.R
import eu.emufii.app.library.Rom
import eu.emufii.app.library.RomsRepository
import eu.emufii.app.profile.ProfileSync
import eu.emufii.app.profile.spark
import eu.emufii.app.romm.*
import eu.emufii.app.ui.components.GhostButton
import eu.emufii.app.ui.components.PadDialog
import eu.emufii.app.ui.components.PadDialogText
import eu.emufii.app.ui.components.PadTextField
import eu.emufii.app.ui.components.PrimaryButton
import eu.emufii.app.ui.controlRing
import eu.emufii.app.ui.notify.Notices
import eu.emufii.app.ui.theme.PillShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

private class RommBrowser(val context: Context, private val scope: CoroutineScope) {
    val account = RommAccount(context)
    val library = RommLibrary(context)
    var api by mutableStateOf<RommApi?>(null)
    var address by mutableStateOf("")
    var token by mutableStateOf("")
    var platforms by mutableStateOf(emptyList<RommPlatform>())
    var platform by mutableStateOf<RommPlatform?>(null)
    var search by mutableStateOf("")
    var query by mutableStateOf("")
    var page by mutableStateOf<RommPage?>(null)
    var installed by mutableStateOf(emptyMap<Long, Rom>())
    var selected by mutableStateOf<RommGame?>(null)
    var saves by mutableStateOf<List<RommSave>?>(null)
    var error by mutableStateOf<Int?>(null)
    var progress by mutableLongStateOf(0L)
    var task by mutableStateOf<Job?>(null)
    var status by mutableIntStateOf(R.string.romm_loading)
    var automatic by mutableStateOf(false)

    fun run(label: Int = R.string.romm_loading, action: suspend () -> Unit) {
        if (task != null) return
        status = label
        error = null
        progress = 0L
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when ((e as? RommFailure)?.issue) {
                    RommIssue.ADDRESS -> R.string.romm_address_error
                    RommIssue.ACCESS -> R.string.romm_access_error
                    RommIssue.SECRET -> R.string.romm_secret_error
                    RommIssue.FOLDER -> R.string.romm_folder_error
                    RommIssue.EXISTS -> R.string.romm_exists
                    RommIssue.INCOMPLETE -> R.string.romm_incomplete
                    RommIssue.FORMAT -> R.string.romm_format_error
                    RommIssue.UNSUPPORTED -> R.string.romm_unsupported
                    RommIssue.SAVE -> R.string.romm_save_error
                    RommIssue.CONFLICT -> R.string.romm_conflict
                    else -> when (e) {
                        is SecurityException -> R.string.romm_folder_error
                        is JSONException -> R.string.romm_format_error
                        else -> R.string.romm_server_error
                    }
                }
            } finally {
                task = null
            }
        }
        task = job
        job.start()
    }

    fun connect(saved: Boolean) = run {
        val client = if (saved) withContext(Dispatchers.IO) { account.read() } ?: throw RommFailure(RommIssue.SECRET)
            else RommApi(address, token.trim())
        address = client.server
        if (saved) api = client
        val consoles = client.platforms()
        val first = client.games()
        val local = library.installed(client, first.games)
        if (!saved) withContext(Dispatchers.IO) { account.save(client, token.trim()) }
        token = ""
        api = client
        platforms = consoles
        installed = local
        page = first
        automatic = library.automatic(client)
    }

    fun browse(client: RommApi, filter: RommPlatform?, term: String, offset: Int = 0) = run {
        val result = client.games(term, filter?.id, offset)
        installed = library.installed(client, result.games)
        page = result
        platform = filter
        query = term
        search = term
    }

    fun disconnect() = run {
        library.setAutomatic(null)
        withContext(Dispatchers.IO) { account.clear() }
        api = null
        page = null
        platforms = emptyList()
        installed = emptyMap()
        search = ""
        query = ""
        platform = null
        address = ""
        token = ""
    }
}

@Composable
internal fun RommDialog(pickFolder: () -> Unit, onImported: () -> Unit, dismiss: () -> Unit, play: ((Rom) -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { RommBrowser(context.applicationContext, scope) }
    val client = state.api
    val game = state.selected
    val busy = state.task != null
    val local = game?.let { state.installed[it.id] }
    val repo = remember { RomsRepository.get(context) }
    var folders by remember { mutableStateOf(emptyList<Pair<Uri, String>>()) }
    var destination by remember { mutableStateOf<Uri?>(null) }
    LifecycleResumeEffect(Unit) {
        folders = listOfNotNull(
            repo.savedFolderUri()?.let { it to repo.savedFolderLabel().orEmpty() },
            repo.secondFolderUri()?.let { it to repo.secondFolderLabel().orEmpty() }
        )
        if (folders.none { it.first == destination }) destination = folders.firstOrNull()?.first
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { if (state.account.saved) state.connect(saved = true) }
    val back: () -> Unit = {
        state.error = null
        when {
            busy -> state.task?.cancel()
            state.saves != null -> state.saves = null
            game != null -> state.selected = null
            else -> dismiss()
        }
    }

    fun downloadAnd(open: ((Rom) -> Unit)?) {
        val tree = destination ?: return
        if (game == null || client == null) return
        state.run(R.string.romm_downloading) {
            val rom = importRommGame(context.applicationContext, client, game, tree) { state.progress = it }
            state.installed = state.installed + (game.id to rom)
            onImported()
            if (open != null) open(rom) else Notices.success(context.getString(R.string.romm_imported))
        }
    }

    PadDialog(
        title = stringResource(R.string.romm_title),
        onDismiss = back,
        dismissOnOutside = !busy,
        maxWidth = 610.dp,
        actions = {
            GhostButton(stringResource(when {
                busy -> R.string.common_cancel
                game != null -> R.string.panel_hint_back
                else -> R.string.common_close
            }), back)
            when {
                busy -> Unit
                client == null -> PrimaryButton(stringResource(R.string.romm_connect), { state.connect(false) },
                    enabled = state.address.isNotBlank())
                game == null -> GhostButton(stringResource(R.string.romm_disconnect), state::disconnect)
                state.saves != null -> Unit
                local != null && play != null -> PrimaryButton(stringResource(R.string.romm_play), { play(local) })
                local == null && game.console != null -> {
                    val tree = destination
                    if (tree == null) PrimaryButton(stringResource(R.string.lib_choose_folder), pickFolder)
                    else PrimaryButton(stringResource(if (play == null) R.string.romm_import else R.string.romm_play_download),
                        { downloadAnd(play) })
                }
            }
        }
    ) {
        state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (busy) {
            PadDialogText(stringResource(state.status))
            if (game != null && state.status == R.string.romm_downloading) {
                PadDialogText(Formatter.formatShortFileSize(context, state.progress) + " / " + game.sizeLabel())
                if (game.bytes > 0) LinearProgressIndicator(
                    progress = { (state.progress.toFloat() / game.bytes).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth()
                ) else LinearProgressIndicator(Modifier.fillMaxWidth())
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (client == null) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PadDialogText(stringResource(R.string.romm_hint))
                PadTextField(state.address, { state.address = it.take(512) }, label = stringResource(R.string.romm_server),
                    placeholder = "https://romm.example.org", keyboardType = KeyboardType.Uri)
                PadTextField(state.token, { state.token = it.take(2048) }, label = stringResource(R.string.romm_token),
                    placeholder = "rmm_…", keyboardType = KeyboardType.Password)
                PadDialogText(stringResource(R.string.romm_token_hint))
                if (state.account.saved) GhostButton(stringResource(R.string.romm_disconnect), state::disconnect)
            }
        } else if (game == null) {
            Catalogue(state, client)
        } else if (state.saves != null) {
            SaveTransfers(state, client, game, local)
        } else {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GameSummary(client, game, local != null)
                PadDialogText(game.filename)
                if (local == null && game.console == null) PadDialogText(stringResource(R.string.romm_unsupported))
                if (local == null && game.console != null) {
                    for ((uri, label) in folders) {
                        TextButton(modifier = Modifier.controlRing(PillShape), onClick = { destination = uri }) {
                            RadioButton(selected = uri == destination, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text("$label/${game.console.wireName}")
                        }
                    }
                }
                if (local == null && game.console != null && play != null && destination != null) {
                    GhostButton(stringResource(R.string.romm_import), { downloadAnd(null) })
                }
                GhostButton(stringResource(R.string.romm_saves), {
                    state.run { state.saves = client.saves(game.id) }
                })
            }
        }
    }
}

@Composable
private fun RommGame.sizeLabel() = if (bytes > 0) Formatter.formatShortFileSize(LocalContext.current, bytes) else "—"

@Composable
private fun GameSummary(client: RommApi, game: RommGame, installed: Boolean) {
    val cover by produceState<ByteArray?>(null, client, game.id) {
        val path = game.thumb ?: game.cover ?: return@produceState
        try {
            value = client.image(path)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            value = null
        }
    }
    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Surface(modifier = Modifier.size(46.dp, 58.dp), shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceVariant) {
            if (cover != null) AsyncImage(cover, null, Modifier.fillMaxSize())
            else Box(contentAlignment = Alignment.Center) { Text(game.console?.shortLabel ?: "—", maxLines = 1) }
        }
        Column(Modifier.weight(1f)) {
            Text(game.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(game.platform, game.sizeLabel()).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
        if (installed) Text(stringResource(R.string.romm_local), color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Catalogue(state: RommBrowser, client: RommApi) {
    val page = state.page
    if (page == null) {
        PrimaryButton(stringResource(R.string.romm_retry), { state.connect(true) })
        return
    }
    var menu by remember { mutableStateOf(false) }
    val profile by remember { ProfileSync.get(state.context) }.server.collectAsStateWithLifecycle()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PadDialogText(client.server)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PadTextField(state.search, { state.search = it.take(160) }, Modifier.weight(1f),
                placeholder = stringResource(R.string.romm_search))
            GhostButton(stringResource(R.string.romm_search), { state.browse(client, state.platform, state.search) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(modifier = Modifier.controlRing(PillShape), onClick = { menu = true }) {
                    Text((state.platform?.name ?: stringResource(R.string.romm_all)) + " ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.romm_all)) },
                        onClick = { menu = false; state.browse(client, null, state.search) })
                    for (platform in state.platforms) DropdownMenuItem(text = { Text(platform.name) }, onClick = {
                        menu = false
                        state.browse(client, platform, state.search)
                    })
                }
            }
            if (page.games.isNotEmpty()) Text("${page.offset + 1}–${page.offset + page.games.size} / ${page.total}",
                style = MaterialTheme.typography.labelLarge)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.romm_auto), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.romm_auto_hint), style = MaterialTheme.typography.bodySmall)
                if (state.automatic && !profile.spark) Text(stringResource(R.string.romm_paused),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            val canToggle = profile.spark || state.automatic
            val toggle = {
                val enable = !state.automatic
                if (!enable || profile.spark) {
                    state.library.setAutomatic(if (enable) client else null)
                    state.automatic = enable
                }
            }
            Switch(checked = state.automatic, enabled = canToggle, onCheckedChange = { toggle() },
                modifier = Modifier.controlRing(PillShape, enabled = canToggle, onActivate = toggle))
        }
        if (page.games.isEmpty()) PadDialogText(stringResource(R.string.romm_empty))
        for (game in page.games) key(game.id) {
            val choose = { state.selected = game; state.error = null }
            val shape = RoundedCornerShape(14.dp)
            Surface(onClick = choose, shape = shape, modifier = Modifier.controlRing(shape, onActivate = choose),
                color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                GameSummary(client, game, game.id in state.installed)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = page.offset > 0, modifier = Modifier.controlRing(PillShape, enabled = page.offset > 0), onClick = {
                state.browse(client, state.platform, state.query, (page.offset - RommApi.PAGE).coerceAtLeast(0))
            }) { Text(stringResource(R.string.romm_previous)) }
            TextButton(enabled = page.hasNext, modifier = Modifier.controlRing(PillShape, enabled = page.hasNext), onClick = {
                state.browse(client, state.platform, state.query, page.offset + page.games.size)
            }) { Text(stringResource(R.string.romm_next)) }
        }
    }
}

@Composable
private fun SaveTransfers(state: RommBrowser, client: RommApi, game: RommGame, rom: Rom?) {
    val context = LocalContext.current
    val local = rom?.nativeSave(context)
    var restore by remember { mutableStateOf<RommSave?>(null) }
    var export by remember { mutableStateOf<RommSave?>(null) }
    fun upload(uri: Uri?) = state.run {
        state.library.send(client, game, uri, local)
        Notices.success(context.getString(R.string.romm_sent))
        state.saves = client.saves(game.id)
    }
    fun receive(save: RommSave, uri: Uri?) = state.run {
        state.library.receive(client, game, save, uri, local)
        Notices.success(context.getString(R.string.romm_received))
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) upload(uri)
    }
    val writer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val save = export
        if (save != null && uri != null) receive(save, uri)
        export = null
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(game.title, style = MaterialTheme.typography.titleMedium)
        val confirm = restore
        if (confirm != null) {
            PadDialogText(stringResource(R.string.romm_restore_hint, confirm.name))
            PrimaryButton(stringResource(R.string.romm_restore), { receive(confirm, null) })
            GhostButton(stringResource(R.string.common_cancel), { restore = null })
            return@Column
        }
        PadDialogText(stringResource(R.string.romm_manual))
        if (local?.isFile == true) GhostButton(stringResource(R.string.romm_send_local), { upload(null) })
        GhostButton(stringResource(R.string.romm_upload), { picker.launch(arrayOf("*/*")) })
        if (state.saves.isNullOrEmpty()) PadDialogText(stringResource(R.string.romm_no_saves))
        for (save in state.saves.orEmpty()) {
            HorizontalDivider()
            Text(save.name, style = MaterialTheme.typography.titleSmall)
            PadDialogText(save.date.take(16).replace('T', ' ') + " · " + Formatter.formatShortFileSize(context, save.size))
            Row {
                TextButton(modifier = Modifier.controlRing(PillShape), onClick = { export = save; writer.launch(save.name) }) {
                    Text(stringResource(R.string.romm_export))
                }
                if (local != null && save.name.endsWith(".srm", true)) {
                    TextButton(modifier = Modifier.controlRing(PillShape), onClick = { restore = save }) { Text(stringResource(R.string.romm_restore)) }
                }
            }
        }
    }
}
