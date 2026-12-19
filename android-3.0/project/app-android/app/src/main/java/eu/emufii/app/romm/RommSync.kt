package eu.emufii.app.romm

import kotlinx.coroutines.CancellationException
import java.security.MessageDigest

internal const val EMUFII_SLOT = "emufii"

internal enum class SaveAction { SAME, DOWNLOAD, UPLOAD, CONFLICT }

internal fun saveAction(local: String?, remote: String?, previous: String?): SaveAction = when {
    local == remote -> SaveAction.SAME
    local == null -> SaveAction.DOWNLOAD
    remote == null && previous == null -> SaveAction.UPLOAD
    remote == null -> SaveAction.CONFLICT
    local == previous -> SaveAction.DOWNLOAD
    remote == previous -> SaveAction.UPLOAD
    else -> SaveAction.CONFLICT
}

internal fun ByteArray.saveDigest() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }

internal suspend fun syncRommSave(
    api: RommApi, game: Long, filename: String, local: ByteArray?, previous: String?, beforePlay: Boolean,
    allowed: () -> Boolean, restore: (ByteArray) -> Unit, record: (String?) -> Unit,
) {
    fun checkAccess() {
        if (!allowed()) throw CancellationException()
    }

    checkAccess()
    val slot = api.saves(game).firstOrNull { it.slot == EMUFII_SLOT }
    checkAccess()
    if (slot != null && !slot.name.endsWith(".srm", true)) throw RommFailure(RommIssue.SAVE)
    val remote = slot?.let { api.saveBytes(it) }
    val hash = local?.saveDigest()
    checkAccess()
    when (saveAction(hash, remote?.saveDigest(), previous)) {
        SaveAction.SAME -> record(hash)
        SaveAction.DOWNLOAD -> if (beforePlay) {
            restore(checkNotNull(remote))
            record(remote.saveDigest())
        }
        SaveAction.UPLOAD -> {
            api.upload(game, filename, checkNotNull(local), EMUFII_SLOT)
            record(hash)
        }
        SaveAction.CONFLICT -> throw RommFailure(RommIssue.CONFLICT)
    }
}
