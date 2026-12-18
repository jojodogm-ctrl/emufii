package com.mpds.online

// Exact metadata from tools/nifi2-web/game-identities.mjs. No game payloads.
internal object RoomInvitationPins {
    val games: Map<String, Any?> by lazy {
        @Suppress("UNCHECKED_CAST")
        (RoomDirectory.parseStrictJson(DATA) as Map<String, Any?>)
    }
    private const val DATA = """
{
  "mkds": {
    "profile": "mkds-us-authority-v1",
    "pipeline": "mkds-authority-menu-p8-q64-pair-v1",
    "rom": "0ea8a91a0ae3e9db26337c25a6a8568f6737fa36c1e0761988c0fa0ecbf210ed",
    "bytes": 33554432,
    "cold": {
      "2": "12d211779bbd5150033318dab300dfab6ae8d8e3ccde3e823585c86e985eb847",
      "3": "685575ce686cb8cb5634a95a88b9653a023438aa0616aea799e257e283a37daa",
      "4": "a02571c43917d9c4729b6c52fa22b18f3bd124ee5272c2245a0a70d1c7e291c0",
      "5": "10bd2889afb90cfa38dba7cd6c68b6a9ccbfb4ed75bd7ff98319616b70718121",
      "6": "492fae2bed55fafd9f5ce1c6299182858d6435232d171ed97e057051abdb77c0",
      "7": "7fe2b2bbc8e810520052ca392298c7d881fc3fbadc9915c1f1872e941f39f100",
      "8": "22b9bd339176306645fd6b91fd19663663f361fc76dce4c8adff3664984a2028"
    }
  },
  "dkr": {
    "profile": "dkr-eu-sdk-room-v1",
    "pipeline": "dkr-awdp-sdk3-room-v1",
    "rom": "c29bb5a082bc4c8507e08f7ab6fcb2ef825ba079897e32f487c872172cc9946d",
    "bytes": 33554432,
    "set": "41de92e57dcf38531fead66354b3d0c243831424d7c34740abc2eba7df9dde66"
  }
}
"""
}
