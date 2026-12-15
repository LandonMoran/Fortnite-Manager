package com.fortnitecloudsync.ui

import android.app.Activity
import com.fortnitecloudsync.data.BattleRoyale
import com.fortnitecloudsync.data.BattleRoyalePair

/**
 * Every action the shell can take, wired to the view model in one place.
 *
 * It lives here, not in `MainActivity`, so neither file grows past a size that is
 * hard to read and hard to push.
 */
internal fun shellActions(
    viewModel: MainViewModel,
    activity: Activity,
    onAddShortcut: () -> Unit
): ShellActions = ShellActions(
    selectTab = { tab -> viewModel.selectTab(tab) },
    resumed = { viewModel.shellResumed() },
    paused = { viewModel.shellPaused() },
    refreshParty = { viewModel.refreshParty() },
    cancelModeChoice = { viewModel.cancelModeChoice() },
    chooseTeam = { team -> viewModel.chooseTeam(team) },
    chooseFill = { fill -> viewModel.chooseFill(fill) },
    choosePrivacy = { open -> viewModel.choosePrivacy(open) },
    keepPrivacy = { viewModel.keepPrivacy() },
    cancelChange = { viewModel.cancelChange() },
    fill = { fill -> viewModel.setFill(fill) },
    islandPrivate = { private -> viewModel.setIslandPrivacy(private) },
    confirmSwitch = { viewModel.confirmSwitch() },
    cancelSwitch = { viewModel.cancelSwitch() },
    search = { query -> viewModel.searchModes(query) },
    searchLive = { viewModel.searchLive() },
    switchResult = { result -> viewModel.switchToResult(result) },
    loadDiscover = { viewModel.loadDiscover() },
    refreshDiscover = { viewModel.refreshDiscover() },
    switchDiscover = { row -> viewModel.switchToDiscover(row) },
    startPair = { pair -> viewModel.startBattleRoyale(pair) },
    toggleRanked = { pair -> viewModel.speakRanked(pair) },
    acceptInvite = { invite -> viewModel.acceptInvite(invite) },
    declineInvite = { invite -> viewModel.declineInvite(invite) },
    acceptRequest = { request -> viewModel.acceptJoinRequest(request) },
    declineRequest = { request -> viewModel.declineJoinRequest(request) },
    joinability = { open -> viewModel.setJoinability(open) },
    leaveParty = { viewModel.leaveParty() },
    promoteMember = { id, name -> viewModel.promoteMember(id, name) },
    kickMember = { id, name -> viewModel.kickMember(id, name) },
    friendQuery = { query -> viewModel.searchFriends(query) },
    loadFriends = { viewModel.loadFriends() },
    inviteFriend = { friend -> viewModel.inviteFriend(friend) },
    openPartyChat = { viewModel.openPartyChat() },
    openWhisper = { friend -> viewModel.openWhisper(friend) },
    closeChat = { viewModel.closeChat() },
    chatDraft = { text -> viewModel.chatDraft(text) },
    sendChat = { viewModel.sendChat() },
    openSettings = { pane -> viewModel.openSettingsPane(pane) },
    editSettings = { viewModel.openSettingsEditor() },
    backFromSettings = { viewModel.closeSettingsEditor() },
    applySetting = { id, value -> viewModel.applySetting(id, value) },
    discardSettings = { viewModel.discardSettings() },
    saveSettings = { viewModel.saveSettings(activity) },
    saySettingsBackup = { viewModel.sayLatestBackup(activity) },
    pickSettingsFile = { name -> viewModel.chooseSettingsFile(name) },
    retrySettingsFiles = { viewModel.openSettingsEditor() },
    announceOnOpen = { on -> viewModel.setAnnounceStatusOnOpen(on) },
    resultDetail = { detail -> viewModel.setResultDetail(detail) },
    resultsPerPage = { size -> viewModel.setResultsPerPage(size) },
    askBeforeSwitch = { on -> viewModel.setAskBeforeSwitch(on) },
    announceJoinLeave = { on -> viewModel.setAnnounceJoinLeave(on) },
    vibrateOnSwitch = { on -> viewModel.setVibrateOnSwitch(on) },
    wording = { wording -> viewModel.setWording(wording) },
    partyLink = { on -> viewModel.setPartyLink(on) },
    signOut = { viewModel.logout() },
    forgetDevice = { viewModel.forgetDevice() },
    addShortcut = onAddShortcut
)

/**
 * One tap on a Ranked switch: the switch changes the code the row sends and
 * nothing else, so it says only the new code's mode, or why there is none.
 */
private fun MainViewModel.speakRanked(row: BattleRoyalePair) {
    speak(BattleRoyale.flipRanked(row))
}
