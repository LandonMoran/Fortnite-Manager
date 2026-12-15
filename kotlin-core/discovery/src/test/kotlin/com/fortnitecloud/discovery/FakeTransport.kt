package com.fortnitecloud.discovery

/** Records every request and answers from [handler]. No socket is opened. */
class FakeTransport(
    private val handler: (DiscoveryRequest) -> DiscoveryResponse,
) : DiscoveryTransport {
    val requests = mutableListOf<DiscoveryRequest>()

    override fun send(request: DiscoveryRequest): DiscoveryResponse {
        requests.add(request)
        return handler(request)
    }
}

object Fixtures {
    const val USER_TOKEN = "USER-TOKEN"
    const val ACCOUNT_ID = "94b1569506b04f9f8557af611e8c5e47"

    fun search(body: String) = ModeSearch(
        transport = FakeTransport { DiscoveryResponse(200, body) },
        accessToken = USER_TOKEN,
        accountId = ACCOUNT_ID,
    )

    const val BLITZ_SOLO_RECORD = """
{
  "namespace": "fn",
  "accountId": "epic",
  "creatorName": "Epic",
  "mnemonic": "playlist_forbiddenfruitnobuildbrsolo",
  "linkType": "BR:Playlist",
  "metadata": {
    "title": "Blitz Royale",
    "matchmakingV2": {
      "maxTeamSize": 1,
      "maxPlayers": 32,
      "allowSquadFillOption": true
    }
  },
  "version": 12,
  "active": true,
  "disabled": false
}
"""

    const val SEARCH_RESULTS = """
{
  "results": [
    {
      "linkCode": "playlist_forbiddenfruitnobuildbrsolo",
      "isFavorite": false,
      "lastVisited": null,
      "globalCCU": 4000,
      "score": 2.3827636,
      "lockStatus": "UNLOCKED",
      "lockStatusReason": "RATING_THRESHOLD",
      "isVisible": true
    }
  ]
}
"""
}
