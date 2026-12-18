package com.mpds.online

object DsLinkEditions {
    data class Edition(val product: String, val sha256: String, val bytes: Long)

    private val partners = listOf(
        Edition("IPKE", "65f02a56842b75aa92d775d56d657a56fe3fa993550b04dc20704ab82d760105", 134217728L) to
            Edition("IPGE", "51d0f94a16af7d77c067b4cb7d821ba890a13203a2e2c76049623332c0582e20", 134217728L),
        Edition("IRBO", "b9979189d299a0231d01c8885c0d054b706976ffc75427ca59d84e0ce1493034", 268435456L) to
            Edition("IRAO", "b288bb061fd646894f5059f55cd0a1efb13b4f0cfd3d9e06e9e42a5bd9431ac6", 268435456L),
        Edition("IREO", "2e6b2415354aa41471bc7617068dce059a59931bf5c4348a264f8043f297683a", 536870912L) to
            Edition("IRDO", "3e50aec3db401332175a5d2b5fe2a68ac1a05ec63995dba9d1506b1b51837446", 536870912L)
    ).flatMap { (left, right) -> listOf(left.sha256 to right, right.sha256 to left) }.toMap()

    private val tradeJournalEditions = setOf("IRBO", "IRAO", "IREO", "IRDO")

    internal fun usesTradeJournal(sha: String?, bytes: Long?): Boolean =
        partner(sha, bytes)?.product in tradeJournalEditions

    fun partner(hostSha: String?, bytes: Long?): Edition? =
        if (BuildConfig.DS_MULTIPLAYER) partners[hostSha]?.takeIf { it.bytes == bytes } else null
}
