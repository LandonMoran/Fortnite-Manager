from pathlib import Path

EOS = "kotlin-core/eosparties/src/main/kotlin/com/fortnitecloudsync/eosparties/"
EOS_TEST = "kotlin-core/eosparties/src/test/kotlin/com/fortnitecloudsync/eosparties/"


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count == 1, f"{path}: {count} for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


# A failed list read is a plain empty answer, not an exception: the screen says
# one sentence and tries again.
edit(EOS + "Friends.kt", [
    (
        '''    fun all(): List<Friend> {
        lastReadFailed = false
        val root = readSummary() ?: return readFriendList().orEmpty()
        return friendsIn(root["friends"])
    }''',
        '''    fun all(): List<Friend> {
        lastReadFailed = false
        val root = try {
            readSummary()
        } catch (e: PartyException) {
            log(e.speakable)
            null
        }
        if (root != null) return friendsIn(root["friends"])
        return readFriendList().orEmpty()
    }''',
    ),
])

edit(EOS_TEST + "FriendsTest.kt", [
    (
        'assertEquals("Epic refused the friend requests. Sign in again.", e.speakable)',
        'assertEquals(Friends.READ_FAILED, e.speakable)',
    ),
    (
        '''    fun aRefusedReadIsOneSpokenSentence() {
        val transport = RecordingTransport(PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}"""))
        try {
            friends(transport).all()
            fail("expected a PartyException")
        } catch (e: PartyException) {
            assertEquals(403, e.status)
            assertEquals(Friends.READ_FAILED, e.speakable)
        }
    }''',
        '''    fun aRefusedReadSaysItFailedAndKeepsNoEmptyAnswer() {
        val logs = mutableListOf<String>()
        val transport = RecordingTransport(PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}"""))
        val reader = Friends(
            transport = transport,
            accessToken = { TOKEN },
            accountId = ME,
            newCorrelationId = { "correlation-id-for-test" },
            log = { logs.add(it) }
        )

        assertTrue(reader.all().isEmpty())
        assertTrue("the empty answer is not trusted", reader.lastReadFailed)
        assertTrue("the failure is logged: " + logs, logs.any { it.contains("HTTP 403") })
    }''',
    ),
])

print("fix139b: ok")
