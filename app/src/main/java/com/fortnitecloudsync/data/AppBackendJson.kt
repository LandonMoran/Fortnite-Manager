package com.fortnitecloudsync.data

import com.fortnitecloud.cloudsync.EpicCloudFailure
import com.fortnitecloudsync.data.model.CloudFile
import com.fortnitecloudsync.data.model.FortniteSetting
import com.fortnitecloudsync.data.model.FortniteSettingsDelta
import com.fortnitecloudsync.data.model.FortniteSettingsState
import com.fortnitecloudsync.data.model.SettingChoice
import com.fortnitecloudsync.data.model.SettingsGroup
import com.fortnitecloudsync.data.model.SettingsTab
import org.json.JSONArray
import org.json.JSONObject

// The JSON reading for AppBackend. These are moves of the old private helpers:
// same names, same order of work, now at the top of the file instead of inside
// the object, so each file stays small. Nothing here decides anything new.

internal fun JSONObject.text(key: String): String {
    val value = opt(key) ?: return ""
    return if (value == JSONObject.NULL) "" else value.toString()
}

internal fun parseSettingsState(json: JSONObject): FortniteSettingsState {
    if (!json.optBoolean("ok")) {
        return FortniteSettingsState(
            ok = false,
            error = json.text("error").ifBlank {
                "Fortnite settings could not be read. Epic sent no answer. Check your " +
                    "connection, then open the editor again."
            },
            tabs = emptyList(),
            changes = emptyList(),
            status = ""
        )
    }

    val changes = changesOf(json)
    val changedIds = changedIdsOf(json)
    return FortniteSettingsState(
        ok = true,
        error = null,
        tabs = tabsOf(json, changedIds.toSet()),
        changes = changes,
        status = json.text("status")
    )
}

internal fun parseSettingsDelta(json: JSONObject): FortniteSettingsDelta {
    if (!json.optBoolean("ok")) {
        return FortniteSettingsDelta(
            ok = false,
            error = json.text("error").ifBlank {
                "That setting did not change. Epic did not keep it. Choose the value again."
            },
            tabs = emptyList(),
            changes = emptyList(),
            changedIds = emptyList(),
            status = "",
            ms = 0.0
        )
    }

    val changes = changesOf(json)
    val changedIds = changedIdsOf(json)
    return FortniteSettingsDelta(
        ok = true,
        error = null,
        tabs = tabsOf(json, changedIds.toSet()),
        changes = changes,
        changedIds = changedIds,
        status = json.text("status"),
        ms = json.optDouble("ms", 0.0)
    )
}

internal fun changesOf(json: JSONObject): List<String> =
    json.optJSONArray("changes")?.let { array ->
        (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf { it.isNotBlank() }
        }
    } ?: emptyList()

internal fun changedIdsOf(json: JSONObject): List<String> =
    json.optJSONArray("changed_ids")?.let { array ->
        (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf { it.isNotBlank() }
        }
    } ?: emptyList()

internal fun tabsOf(json: JSONObject, changedIds: Set<String>): List<SettingsTab> {
    val tabs = ArrayList<SettingsTab>()
    val tabsArray = json.optJSONArray("tabs") ?: return tabs
    for (i in 0 until tabsArray.length()) {
        val tabObject = tabsArray.optJSONObject(i) ?: continue
        tabs.add(
            SettingsTab(
                name = tabObject.text("name"),
                groups = parseGroups(tabObject.optJSONArray("groups"), changedIds)
            )
        )
    }
    return tabs
}

internal fun parseGroups(groupsArray: JSONArray?, changedIds: Set<String>): List<SettingsGroup> {
    if (groupsArray == null) return emptyList()
    val groups = ArrayList<SettingsGroup>(groupsArray.length())
    for (i in 0 until groupsArray.length()) {
        val groupObject = groupsArray.optJSONObject(i) ?: continue
        groups.add(
            SettingsGroup(
                heading = groupObject.text("heading"),
                settings = parseSettings(groupObject.optJSONArray("settings"), changedIds)
            )
        )
    }
    return groups
}

internal fun parseSettings(settingsArray: JSONArray?, changedIds: Set<String>): List<FortniteSetting> {
    if (settingsArray == null) return emptyList()
    val settings = ArrayList<FortniteSetting>(settingsArray.length())
    for (i in 0 until settingsArray.length()) {
        val settingObject = settingsArray.optJSONObject(i) ?: continue
        settings.add(parseSetting(settingObject, changedIds))
    }
    return settings
}

internal fun parseSetting(json: JSONObject, changedIds: Set<String>): FortniteSetting {
    val choices = ArrayList<SettingChoice>()
    json.optJSONArray("choices")?.let { array ->
        for (i in 0 until array.length()) {
            val choiceObject = array.optJSONObject(i) ?: continue
            choices.add(SettingChoice(choiceObject.text("value"), choiceObject.text("label")))
        }
    }
    val label = json.text("label")
    return FortniteSetting(
        id = json.text("id"),
        section = json.text("section"),
        key = json.text("key"),
        label = label,
        description = json.text("description"),
        showDescription = json.optBoolean("show_description"),
        kind = json.text("kind"),
        value = json.text("value"),
        display = json.text("display"),
        choices = choices,
        gameDefault = if (json.has("default") && !json.isNull("default")) json.text("default") else null,
        min = json.optDouble("min", 0.0),
        max = json.optDouble("max", 0.0),
        step = json.optDouble("step", 1.0),
        decimals = json.optInt("decimals", 0),
        changed = json.text("id") in changedIds
    )
}

internal fun parseCloudFailure(json: JSONObject?): EpicCloudFailure? {
    if (json == null) return null
    fun optionalText(key: String): String? =
        if (json.has(key) && !json.isNull(key)) json.optString(key) else null
    val status = if (json.has("status") && !json.isNull("status")) json.optInt("status") else null
    return EpicCloudFailure(
        method = json.optString("method", ""),
        path = json.optString("path", ""),
        status = status,
        errorCode = optionalText("errorCode"),
        body = json.optString("body", ""),
        source = json.optString("source", ""),
        detail = optionalText("detail"),
    )
}

internal fun parseCloudFiles(filesArray: JSONArray): List<CloudFile> {
    val files = ArrayList<CloudFile>(filesArray.length())
    for (i in 0 until filesArray.length()) {
        val fileObject = filesArray.optJSONObject(i) ?: continue
        parseCloudFile(fileObject)?.let(files::add)
    }
    return files
}

internal fun parseCloudFile(fileObject: JSONObject): CloudFile? {
    fun optionalText(key: String): String? =
        if (fileObject.has(key) && !fileObject.isNull(key)) {
            fileObject.optString(key).takeIf { it.isNotBlank() }
        } else {
            null
        }
    val filename = optionalText("uniqueFilename") ?: return null
    val length = fileObject.optLong("length", 0L)
    val modified = optionalText("lastModified")
        ?: optionalText("uploaded")
        ?: optionalText("updated")
        ?: optionalText("dateModified")
    // Epic lists a SHA-1 for each file. The save compares it with the hash of the file the
    // editor loaded, so a change made in the game is never overwritten.
    val hash = optionalText("hash")
    return CloudFile(
        uniqueFilename = filename,
        length = length,
        lastModified = modified,
        hash = hash
    )
}
