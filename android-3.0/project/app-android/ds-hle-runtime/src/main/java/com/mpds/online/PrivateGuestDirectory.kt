package com.mpds.online

import eu.emufii.dshle.DsHleRuntime

/** Preserve the one typed application retirement signal through directory parsing. */
internal fun privateGuestDirectory(access: DsHleRuntime.GuestAccess): RoomDirectory =
    RoomDirectory(RoomDirectory.Transport { room, operation, token, body ->
        val response = try { access.post(room, operation, token, body) }
        catch (_: DsHleRuntime.GuestAccess.RoundRetired) {
            throw RoomDirectory.DirectoryError(410, "application_round_retired")
        }
        require(response.size <= 65536)
        RoomDirectory.Response(200, "application/json", null, response)
    })
