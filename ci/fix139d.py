from pathlib import Path

TEST = "kotlin-core/eosparties/src/test/kotlin/com/fortnitecloudsync/eosparties/FriendsTest.kt"
file = Path(TEST)
text = file.read_text()

old = '''        val transport = RecordingTransport(PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}"""))
        val reader = Friends('''
new = '''        val refused = PartyResponse(403, """{"errorCode":"errors.com.epicgames.forbidden"}""")
        val transport = RecordingTransport(refused, refused)
        val reader = Friends('''

assert text.count(old) == 1, text.count(old)
file.write_text(text.replace(old, new))

print("fix139d: ok")
