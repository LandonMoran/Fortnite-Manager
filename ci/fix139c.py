from pathlib import Path

EOS = "kotlin-core/eosparties/src/main/kotlin/com/fortnitecloudsync/eosparties/"


def edit(path, pairs):
    file = Path(path)
    text = file.read_text()
    for old, new in pairs:
        count = text.count(old)
        assert count == 1, f"{path}: {count} for {old[:60]!r}"
        text = text.replace(old, new)
    file.write_text(text)


# The summary is the first read now, so the doc and the log must say so.
edit(EOS + "Friends.kt", [
    (
        '''     * Every friend of this account, from the list route the game reads.
     *
     * The summary is the fallback. Its entries carry no presence, so a friend
     * from the summary is said by name only.''',
        '''     * Every friend of this account, from the summary the game's client reads.
     *
     * The list route is the fallback. The summary also has to answer on the
     * Epic `eg1` token: the same URL answered 401 with the EOS party token.''',
    ),
    (
        '''        } catch (e: PartyException) {
            log(e.speakable)
            null
        }''',
        '''        } catch (e: PartyException) {
            val statusPart = if (e.status == null) "no answer" else "HTTP ${e.status}"
            log("Friends: reading your friends failed ($statusPart).")
            null
        }''',
    ),
])

doc = "app/src/main/java/com/fortnitecloudsync/ui/MainViewModelParty.kt"
edit(doc, [
    (
        '''     * The list is read from `/friends/api/v1/{me}/friends`, the route the game
     * reads, and the summary is the fallback. A failed read gets one more try''',
        '''     * The list is read from `/friends/api/v1/{me}/summary`, on the Epic `eg1`
     * token, and the `/friends` list route is the fallback. A failed read gets one more try''',
    ),
])

print("fix139c: ok")
