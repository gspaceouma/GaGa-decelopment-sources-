package app.gagachat.feature.chat.presentation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import app.gagachat.core.common.Constants
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.result.AppError
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.common.util.MediaFileTypes
import app.gagachat.core.data.repository.AlbumUploadItem
import app.gagachat.core.data.repository.AuthRepository
import app.gagachat.core.data.repository.BlockRepository
import app.gagachat.core.data.repository.ConversationRepository
import app.gagachat.core.data.repository.FriendsRepository
import app.gagachat.core.data.repository.LinkPreviewRepository
import app.gagachat.core.data.media.MediaCompressionPolicy
import app.gagachat.core.data.media.Sticker
import app.gagachat.core.data.media.StickerCatalog
import app.gagachat.core.data.media.StickerPack
import app.gagachat.core.data.media.StickerStore
import app.gagachat.core.data.repository.MediaRepository
import app.gagachat.core.data.repository.MessageRepository
import app.gagachat.core.data.repository.NearbyMessageTransport
import app.gagachat.core.data.repository.NearbyTransportKind
import app.gagachat.core.data.repository.NearbyPairingQr
import app.gagachat.core.data.repository.NearbyPeerDevice
import app.gagachat.core.data.repository.NearbyTransportSessionState
import app.gagachat.core.data.repository.SavedPlacesRepository
import app.gagachat.core.data.repository.UserRepository
import app.gagachat.core.data.repository.mediaKindLabel
import app.gagachat.core.data.repository.mediaUploadLimit
import app.gagachat.core.data.repository.mediaUploadLimitMb
import app.gagachat.core.data.preferences.ChatBackground
import app.gagachat.core.data.preferences.DraftStore
import app.gagachat.core.data.preferences.SettingsCenterPreferences
import kotlinx.coroutines.flow.first
import app.gagachat.core.model.Conversation
import app.gagachat.core.model.ConversationMember
import app.gagachat.core.model.ConversationType
import app.gagachat.core.model.LinkPreview
import app.gagachat.core.model.Mention
import app.gagachat.core.model.Message
import app.gagachat.core.model.PinnedMessage
import app.gagachat.core.model.sharedContactAccountId
import app.gagachat.core.model.MessageStatus
import app.gagachat.core.model.MessageType
import app.gagachat.core.model.SavedPlace
import app.gagachat.core.model.SplitBillMath
import app.gagachat.core.model.User
import app.gagachat.core.model.extractMentions
import app.gagachat.core.model.mentionableMembers
import app.gagachat.core.model.UserStatus
import app.gagachat.core.ui.util.TimeFormat
import app.gagachat.core.ui.util.toUserMessage
import app.gagachat.feature.chat.presentation.components.VoiceRecorder
import app.gagachat.feature.chat.location.LiveLocationService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.function.Consumer
import javax.inject.Inject
import kotlin.coroutines.resume

/**
 * Complete UI state for the Chat Room. Everything the screen renders flows from
 * here so the layout stays a pure function of state (and therefore survives
 * process death / rotation without losing the reply, edit or selection target).
 */
data class ChatUiState(
    val conversationId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val avatarUrl: String? = null,
    val messages: List<Message> = emptyList(),
    val currentUserId: String = "",
    val otherUserId: String = "",
    // Resolved peer identity (never "Unknown" — see User.displayLabel).
    val otherUserName: String = "",
    val otherUserAvatar: String? = null,
    val otherUserStatus: UserStatus = UserStatus.OFFLINE,
    val otherUserLastSeen: Long? = null,
    val draft: String = "",
    val isLoadingOlder: Boolean = false,
    val hasMoreOlder: Boolean = true,
    val errorMessage: String? = null,
    val noticeMessage: String? = null,
    val replyTo: Message? = null,
    val editingMessage: Message? = null,
    val selectedMessage: Message? = null,
    val isOtherTyping: Boolean = false,
    val isRecording: Boolean = false,
    val recordingElapsedMs: Long = 0L,
    /** Rolling mic levels for the recording waveform (most recent last). */
    val recordingLevels: List<Float> = emptyList(),
    /** True when this conversation is a group or channel (drives the header). */
    val isGroup: Boolean = false,
    /** Participant count for group/channel headers. */
    val memberCount: Int = 0,
    val members: List<ConversationMember> = emptyList(),
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isOnline: Boolean = true,
    /** The current user's last-read marker, used to place the unread divider. */
    val myLastReadMessageId: String? = null,
    /** User-selected chat wallpaper behind the message list. */
    val chatBackground: ChatBackground = ChatBackground.DEFAULT,
    /** True if this conversation overrides the global wallpaper. */
    val hasCustomChatBackground: Boolean = false,
    /** Whether notifications are muted for this conversation. */
    val isMuted: Boolean = false,
    /** F22: server-side search hits across the full history. */
    val searchResults: List<Message> = emptyList(),
    /** Server-authoritative conversation-level pins cached locally. */
    val pinnedMessages: List<PinnedMessage> = emptyList(),
    /**
     * Server message ids the signed-in user has bookmarked. Drives the filled
     * vs outlined star on each bubble and the "Star"/"Unstar" menu label.
     */
    val savedMessageIds: Set<String> = emptySet(),
    /**
     * Everyone who can be `@mentioned` in this chat, already excluding the
     * signed-in user. Empty in a direct chat until the member list loads, which
     * is why the composer hides the suggestion panel rather than showing an
     * empty one.
     */
    val mentionCandidates: List<Mention> = emptyList(),
    /** True when this group restricts posting to owners/admins. */
    val announcementsOnly: Boolean = false,
    /** Completed voice transcripts, keyed by server message id. */
    val transcripts: Map<String, String> = emptyMap(),
    /** Message ids whose transcription request is currently in flight. */
    val transcribingMessageIds: Set<String> = emptySet(),
    /** Per-message transcription failures, cleared on retry. */
    val transcriptErrors: Map<String, String> = emptyMap(),
    val nearbySession: NearbyTransportSessionState = NearbyTransportSessionState.Disconnected,
) {
    /** The transcript already fetched for [messageId], if any. */
    fun transcriptFor(messageId: String): String? = transcripts[messageId]

    /** True while [messageId] is being transcribed. */
    fun isTranscribing(messageId: String): Boolean = messageId in transcribingMessageIds

    /** The last transcription error for [messageId], if any. */
    fun transcriptErrorFor(messageId: String): String? = transcriptErrors[messageId]

    /**
     * A transcript is requested at most once per message: a cached result or an
     * in-flight request both suppress a second call.
     */
    fun canRequestTranscript(messageId: String): Boolean =
        messageId.isNotBlank() &&
            messageId !in transcripts &&
            messageId !in transcribingMessageIds

    val isEditing: Boolean get() = editingMessage != null

    /**
     * Whether the signed-in user may send here. Always true outside an
     * announcements-only group; inside one, only owners/admins qualify.
     */
    val canPost: Boolean
        get() = !announcementsOnly ||
            members.firstOrNull { it.userId == currentUserId }?.isAdmin == true

    /** True when at least one outgoing message is still queued for delivery. */
    val hasQueued: Boolean get() = messages.any { it.status == MessageStatus.PENDING }

    /**
     * Messages matching the active in-chat search query (empty query = all).
     * F22: merges the locally-cached matches with server-side hits so results
     * cover the whole history, not just the pages already loaded.
     */
    val visibleMessages: List<Message>
        get() = if (isSearching && searchQuery.isNotBlank()) {
            val q = searchQuery.trim()
            val local = messages.filter { it.text?.contains(q, ignoreCase = true) == true }
            (local + searchResults)
                .distinctBy { it.localId }
                .sortedBy { it.sortTimestamp }
        } else {
            messages
        }
}

/** Transient voice-recording state driven by the composer's mic button. */
data class RecordingState(
    val isActive: Boolean = false,
    val elapsedMs: Long = 0L,
    /** Rolling window of normalised 0f..1f mic levels powering the waveform. */
    val levels: List<Float> = emptyList(),
)

/** Number of mic samples retained for the recording waveform. */
private const val MAX_RECORDING_LEVELS = 48

/** Cached fixes older than two minutes are never silently shared as "current". */
internal const val MAX_SHARE_LOCATION_FIX_AGE_MS = 120_000L

internal fun isUsableSharedLocationFix(
    latitude: Double,
    longitude: Double,
    timestampMillis: Long,
    nowMillis: Long,
): Boolean = latitude.isFinite() && longitude.isFinite() &&
    latitude in -85.0511..85.0511 && longitude in -180.0..180.0 &&
    timestampMillis > 0L &&
    (nowMillis - timestampMillis) in -30_000L..MAX_SHARE_LOCATION_FIX_AGE_MS

/**
 * F21: a located fix waiting for the user to confirm before it is shared. The
 * age and accuracy are surfaced in the confirmation sheet so the user knows how
 * fresh/reliable the pin is (a stale or very coarse fix is a privacy risk).
 */
data class LocationPreview(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float?,
    val ageMillis: Long,
    val provider: String?,
)

/** Bundled composer-side state (reply target, edit target, selection, typing, notices, recording). */
private data class ComposerState(
    val reply: Message?,
    val editing: Message?,
    val selected: Message?,
    val typing: Boolean,
    val notice: String?,
    val recording: RecordingState,
)

/** Bundled list/search/loading flags for the main combine. */
private data class ChatFlags(
    val isLoadingOlder: Boolean,
    val hasMoreOlder: Boolean,
    val error: String?,
    val searchQuery: String,
    val isSearching: Boolean,
    val searchResults: List<Message> = emptyList(),
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val viewOnceApi: app.gagachat.core.network.rest.ViewOncePhotoApi,
    private val savedMessagesRepository: app.gagachat.core.data.repository.SavedMessagesRepository,
    private val privacyApi: app.gagachat.core.network.rest.SupabaseRestApi,
    private val splitBillApi: app.gagachat.core.network.rest.SplitBillApi,
    private val transcribeApi: app.gagachat.core.network.rest.TranscribeApi,
    savedStateHandle: SavedStateHandle,
    private val messageRepository: MessageRepository,
    private val nearbyMessageTransport: NearbyMessageTransport,
    private val conversationRepository: ConversationRepository,
    private val userRepository: UserRepository,
    private val mediaRepository: MediaRepository,
    private val linkPreviewRepository: LinkPreviewRepository,
    private val authRepository: AuthRepository,
    private val blockRepository: BlockRepository,
    private val friendsRepository: FriendsRepository,
    private val savedPlacesRepository: SavedPlacesRepository,
    private val networkMonitor: NetworkMonitor,
    private val settingsPreferences: app.gagachat.core.data.preferences.SettingsPreferences,
    private val settingsCenter: SettingsCenterPreferences,
    private val draftStore: DraftStore,
    private val soundPlayer: app.gagachat.core.data.media.GagaSoundPlayer,
    private val stickerCatalog: StickerCatalog,
    private val stickerStore: StickerStore,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    fun createSplitBill(
        title: String,
        totalMinor: Long,
        currency: String,
        participantIds: List<String>,
        sourceMessageId: String?,
    ) = viewModelScope.launch {
        try {
            val ids = participantIds.distinct().filter { it.isNotBlank() }
            if (ids.size < 2) {
                showNotice("Choose at least two people for the split.")
                return@launch
            }
            val shares = SplitBillMath.equalShares(totalMinor, ids.size)
            splitBillApi.create(
                id = java.util.UUID.randomUUID().toString(),
                chatId = conversationId,
                sourceMessage = sourceMessageId?.takeIf { it.isNotBlank() },
                title = title.trim().take(160),
                totalMinor = totalMinor,
                currency = currency,
                dueAt = null,
                participantIds = ids,
                shareMinors = shares,
            )
            showNotice("Split bill created. Everyone in the split can track their share.")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            showNotice("Could not create the split bill. Check the selected people and try again.")
        }
    }

    fun saveMessage(message: Message) = viewModelScope.launch {
        val serverId = message.serverMessageId
        if (serverId.isNullOrBlank()) { showNotice("Wait for this message to sync before saving it."); return@launch }
        val saved = app.gagachat.core.model.SavedMessage(
            id = java.util.UUID.randomUUID().toString(), userId = authRepository.sessionFlow.value?.userId.orEmpty(),
            messageId = serverId, chatId = message.conversationId, senderId = message.senderId,
            content = message.text, type = message.type.name.lowercase(), mediaUrl = message.mediaUrl,
        )
        when (savedMessagesRepository.save(saved)) {
            is AppResult.Success -> showNotice("Saved privately. Open Me → Saved Messages.")
            else -> showNotice("Could not save this message. Check your connection and try again.")
        }
    }

    /**
     * Star/unstar from a bubble. This is a toggle: tapping it on an already
     * saved message removes the bookmark instead of inserting a duplicate row,
     * which is what [saveMessage] alone would do.
     */
    fun toggleStar(message: Message) = viewModelScope.launch {
        val serverId = message.serverMessageId
        if (serverId.isNullOrBlank()) {
            showNotice("Wait for this message to sync before saving it.")
            return@launch
        }
        val existing = savedMessagesRepository.savedMessages.value
            .firstOrNull { it.messageId == serverId }
        if (existing != null) {
            when (savedMessagesRepository.delete(existing.id)) {
                is AppResult.Success -> showNotice("Removed from Saved Messages.")
                else -> showNotice("Could not remove this bookmark. Check your connection and try again.")
            }
            return@launch
        }
        val saved = app.gagachat.core.model.SavedMessage(
            id = java.util.UUID.randomUUID().toString(),
            userId = authRepository.sessionFlow.value?.userId.orEmpty(),
            messageId = serverId,
            chatId = message.conversationId,
            senderId = message.senderId,
            content = message.text,
            type = message.type.name.lowercase(),
            mediaUrl = message.mediaUrl,
        )
        when (savedMessagesRepository.save(saved)) {
            is AppResult.Success -> showNotice("Saved privately. Open Me → Saved Messages.")
            else -> showNotice("Could not save this message. Check your connection and try again.")
        }
    }

    private val conversationId: String = savedStateHandle.get<String>("conversationId").orEmpty()

    // Restore this conversation's unsent draft so leaving and returning never
    // loses what the user was typing (per-conversation drafts).
    private val draft = MutableStateFlow(draftStore.draft(conversationId))

    /** Set as soon as the user types, so a late hydration can't overwrite them. */
    @Volatile
    private var draftTouched = false

    init {
        // Drafts are restored from disk asynchronously, so the first frame can
        // legitimately be empty. Follow the store until the user starts typing
        // instead of reading it once and missing a draft recovered after a kill.
        viewModelScope.launch {
            draftStore.all.collect { all ->
                if (!draftTouched && draft.value.isBlank()) {
                    draft.value = all[conversationId].orEmpty()
                }
            }
        }
    }

    /** Debounces media sends so a double-tap can't enqueue the same file twice. */
    @Volatile
    private var lastMediaSendAt = 0L
    private val messageLimit = MutableStateFlow(Constants.INITIAL_MESSAGE_PAGE_SIZE)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val visibleMessageFlow = messageLimit.flatMapLatest { limit ->
        messageRepository.observeMessages(conversationId, limit)
    }
    private val loadingOlder = MutableStateFlow(false)
    private val hasMoreOlder = MutableStateFlow(true)
    private val error = MutableStateFlow<String?>(null)
    private val notice = MutableStateFlow<String?>(null)
    private val replyTo = MutableStateFlow<Message?>(null)
    private val editing = MutableStateFlow<Message?>(null)
    private val selected = MutableStateFlow<Message?>(null)
    private val recording = MutableStateFlow(RecordingState())
    private val isSearching = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")
    // F22: server-backed search hits (full history), merged with local matches.
    private val searchResults = MutableStateFlow<List<Message>>(emptyList())
    private var searchJob: Job? = null

    // F21: a fix captured by [shareLocation] that is awaiting user confirmation.
    private val _pendingLocation = MutableStateFlow<LocationPreview?>(null)
    val pendingLocation: StateFlow<LocationPreview?> = _pendingLocation.asStateFlow()
    private val _isRefreshingLocation = MutableStateFlow(false)
    val isRefreshingLocation: StateFlow<Boolean> = _isRefreshingLocation.asStateFlow()

    /**
     * Private, owner-scoped location favourites shown in the location picker.
     * Backed by the on-device database and filtered by the signed-in account, so
     * switching users yields an empty list rather than the previous user's pins.
     */
    val savedPlaces: StateFlow<List<SavedPlace>> = savedPlacesRepository.observeSavedPlaces()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Rich link previews keyed by URL (spec area 13). Kept out of [ChatUiState]
     * so a slow/absent preview never blocks message rendering; the bubble reads
     * from this map and shows a card only when an entry exists.
     */
    private val _linkPreviews = MutableStateFlow<Map<String, LinkPreview>>(emptyMap())
    val linkPreviews: StateFlow<Map<String, LinkPreview>> = _linkPreviews.asStateFlow()

    // ---- Voice transcription (speech-to-text for voice notes) ----
    // A transcript is immutable and each request costs money, so results are
    // cached by message id and the in-flight set doubles as the duplicate guard.
    private val transcripts = MutableStateFlow<Map<String, String>>(emptyMap())
    private val transcribingMessageIds = MutableStateFlow<Set<String>>(emptySet())
    private val transcriptErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    private val requestedPreviews = mutableSetOf<String>()

    // ---- Settings Center consumers (Master Spec §8) ----

    /** `chats.enterToSend` — the composer's Enter key sends instead of newlining. */
    val enterToSend: StateFlow<Boolean> = settingsCenter.enterToSend
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** `chats.linkPreviews` — when off, rich previews are never fetched. */
    private val linkPreviewsEnabled: StateFlow<Boolean> = settingsCenter.linkPreviews
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** `chats.typingIndicator` — when off, our typing state is never broadcast. */
    private val typingIndicatorEnabled: StateFlow<Boolean> = settingsCenter.typingIndicator
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // F21b: refreshes an active live-location share until it expires.
    private var liveLocationJob: Job? = null

    private val voiceRecorder = VoiceRecorder(context)
    private var recordingTicker: Job? = null
    private var typingJob: Job? = null

    private val currentUserId: String
        get() = authRepository.sessionFlow.value?.userId.orEmpty()

    /**
     * The signed-in user's own cached profile row.
     *
     * Every outgoing message used to be created with `senderAvatar = null`,
     * which meant the recipient's bubble had no picture to show and fell back
     * to a generic initial even though the sender was perfectly well known.
     * Reading the avatar from the local user cache (the same row the header
     * uses) fixes photos, videos, voice notes, contacts, locations, polls and
     * forwarded messages in one place.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val selfUserFlow: Flow<User?> = authRepository.sessionFlow
        .map { it?.userId.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id.isBlank()) flowOf(null) else userRepository.observeUser(id) }

    /**
     * Hot cache of [selfUserFlow]'s avatar so the send paths (which are plain
     * `suspend` calls, not flows) can read it synchronously. `Eagerly` keeps it
     * warm from the moment the room opens; a null value is harmless because the
     * bubble already falls back to the member row and then to an initial.
     */
    private val myAvatar: StateFlow<String?> = selfUserFlow
        .map { it?.avatar }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Whether the other participant is currently typing (from the realtime cache). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val typingFlow: Flow<Boolean> = conversationRepository.observeConversation(conversationId)
        .map { it?.otherMember(currentUserId)?.userId.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { other -> messageRepository.observeTyping(conversationId, other) }

    /**
     * The peer's resolved [User] row, so the header can show a real name, avatar
     * and presence instead of a raw id or "Unknown".
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val otherUserFlow: Flow<User?> = conversationRepository.observeConversation(conversationId)
        .map { it?.otherMember(currentUserId)?.userId.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id.isBlank()) flowOf(null) else userRepository.observeUser(id) }

    val state: StateFlow<ChatUiState> = combine(
        visibleMessageFlow,
        conversationRepository.observeConversation(conversationId),
        otherUserFlow,
        combine(
            combine(
                combine(loadingOlder, hasMoreOlder, error, searchQuery, isSearching) { l, h, e, q, s ->
                    ChatFlags(isLoadingOlder = l, hasMoreOlder = h, error = e, searchQuery = q, isSearching = s)
                },
                searchResults,
            ) { flags, results -> flags.copy(searchResults = results) },
            settingsPreferences.chatBackgroundForConversation(conversationId),
        ) { flags, selection -> flags to selection },
        combine(
            combine(replyTo, editing, selected) { r, ed, sel -> Triple(r, ed, sel) },
            combine(typingFlow, notice, recording) { t, n, rec -> Triple(t, n, rec) },
            networkMonitor.isOnline,
        ) { (r, ed, sel), (t, n, rec), online ->
            ComposerState(reply = r, editing = ed, selected = sel, typing = t, notice = n, recording = rec) to online
        },
    ) { messages, conversation, otherUser, flagsAndBackground, composerAndOnline ->
        val (flags, chatBackgroundSelection) = flagsAndBackground
        val (composer, online) = composerAndOnline
        ChatUiState(
            conversationId = conversationId,
            title = conversation?.displayTitle(currentUserId) ?: "Chat",
            subtitle = presenceSubtitle(conversation, otherUser, currentUserId),
            avatarUrl = if (conversation?.type == app.gagachat.core.model.ConversationType.GROUP) conversation.avatar else otherUser?.avatar,
            messages = messages,
            currentUserId = currentUserId,
            otherUserId = conversation?.otherMember(currentUserId)?.userId.orEmpty(),
            otherUserName = otherUser?.displayLabel.orEmpty(),
            otherUserAvatar = otherUser?.avatar,
            otherUserStatus = otherUser?.status ?: UserStatus.OFFLINE,
            otherUserLastSeen = otherUser?.lastSeen,
            draft = draft.value,
            isLoadingOlder = flags.isLoadingOlder,
            hasMoreOlder = flags.hasMoreOlder,
            errorMessage = flags.error,
            noticeMessage = composer.notice,
            replyTo = composer.reply,
            editingMessage = composer.editing,
            selectedMessage = composer.selected,
            isOtherTyping = composer.typing,
            isRecording = composer.recording.isActive,
            recordingElapsedMs = composer.recording.elapsedMs,
            recordingLevels = composer.recording.levels,
            isGroup = conversation?.type != null && conversation.type != ConversationType.DIRECT,
            memberCount = conversation?.members?.size ?: 0,
            members = conversation?.members ?: emptyList(),
            mentionCandidates = mentionableMembers(
                conversation?.members.orEmpty().map { member ->
                    Mention(
                        userId = member.userId,
                        displayName = member.displayName?.takeIf { it.isNotBlank() }
                            ?: member.userId.take(8),
                    )
                },
                currentUserId,
            ),
            isSearching = flags.isSearching,
            searchQuery = flags.searchQuery,
            searchResults = flags.searchResults,
            isOnline = online,
            myLastReadMessageId = conversation?.members
                ?.firstOrNull { it.userId == currentUserId }
                ?.lastReadMessageId,
            chatBackground = chatBackgroundSelection.background,
            hasCustomChatBackground = chatBackgroundSelection.isConversationOverride,
            isMuted = conversation?.isMuted ?: false,
            announcementsOnly = conversation?.announcementsOnly ?: false,
        )
    }.combine(draft) { ui, text -> ui.copy(draft = text) }
        .combine(messageRepository.observePinnedMessages(conversationId)) { ui, pins -> ui.copy(pinnedMessages = pins) }
        .combine(savedMessagesRepository.savedMessages) { ui, rows ->
            ui.copy(savedMessageIds = rows.map { it.messageId }.toSet())
        }
        .combine(transcripts) { ui, byId -> ui.copy(transcripts = byId) }
        .combine(transcribingMessageIds) { ui, ids -> ui.copy(transcribingMessageIds = ids) }
        .combine(transcriptErrors) { ui, errors -> ui.copy(transcriptErrors = errors) }
        .combine(nearbyMessageTransport.state) { ui, nearby -> ui.copy(nearbySession = nearby) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState(conversationId = conversationId))

    init {
        viewModelScope.launch { messageRepository.refreshPinnedMessages(conversationId) }
        // Load the bookmark list once so the star on each bubble renders in the
        // right state on first paint instead of after the first tap.
        viewModelScope.launch { savedMessagesRepository.refresh() }
        viewModelScope.launch {
            messageRepository.syncNewMessages(conversationId)
            // A message that reached this device is "delivered" the moment the
            // chat is opened, even before it is read — publishing that receipt is
            // what advances the sender's tick from one check to two. Read receipts
            // are user-controlled (Master Spec §C — privacy); when disabled we
            // still mark messages read locally but never publish the receipt.
            messageRepository.markDelivered(conversationId, currentUserId)
            if (settingsPreferences.readReceiptsEnabled.first()) {
                messageRepository.markRead(conversationId, currentUserId)
            }
        }
        observeIncoming()
    }

    /**
     * Reacts to a new incoming message while the chat is open: plays the in-app
     * message tone (Master Spec §C — message sounds) and publishes the
     * delivery/read receipts, because a message on screen has by definition been
     * received and seen. The first emission (history load) is ignored so opening
     * a chat is silent and never re-publishes receipts for old messages.
     */
    private fun observeIncoming() {
        viewModelScope.launch {
            var lastIncomingId: String? = null
            messageRepository.observeMessages(conversationId).collect { messages ->
                val latestIncoming = messages.lastOrNull { it.senderId != currentUserId }
                val id = latestIncoming?.localId
                if (id != null && id != lastIncomingId) {
                    val isFirstLoad = lastIncomingId == null
                    lastIncomingId = id
                    if (!isFirstLoad) {
                        soundPlayer.playMessageSound()
                        messageRepository.markDelivered(conversationId, currentUserId)
                        if (settingsPreferences.readReceiptsEnabled.first()) {
                            messageRepository.markRead(conversationId, currentUserId)
                        }
                    }
                }
            }
        }
    }

    /**
     * Requests a speech-to-text transcript for a voice message.
     *
     * Only the message id is sent to the server: the Edge Function re-reads the
     * row under the caller's RLS and streams the audio from our own Storage, so
     * the client never handles provider credentials or arbitrary URLs. Results
     * are cached per message because a transcript is immutable and every call
     * costs money; [ChatUiState.canRequestTranscript] is the single gate that
     * prevents duplicate billing.
     */
    fun transcribeVoiceMessage(messageId: String) {
        if (messageId.isBlank()) return
        if (transcripts.value.containsKey(messageId)) return
        if (messageId in transcribingMessageIds.value) return

        transcribingMessageIds.update { it + messageId }
        transcriptErrors.update { it - messageId }
        viewModelScope.launch {
            try {
                val result = transcribeApi.transcribe(messageId)
                transcripts.update { it + (messageId to result.transcript) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = (error as? AppError)?.toUserMessage()
                    ?: "Couldn't transcribe this voice message. Please try again."
                transcriptErrors.update { it + (messageId to message) }
            } finally {
                transcribingMessageIds.update { it - messageId }
            }
        }
    }

    /** Dismisses the inline transcription error so the button reads "Show transcript" again. */
    fun clearTranscriptError(messageId: String) {
        transcriptErrors.update { it - messageId }
    }

    fun onDraftChange(value: String) {
        draftTouched = true
        draft.value = value
        draftStore.set(conversationId, value)
        // Broadcast typing: on while the user is composing, off once they pause.
        if (value.isBlank()) {
            typingJob?.cancel()
            broadcastTyping(false)
        } else if (typingIndicatorEnabled.value) {
            // `chats.typingIndicator` off → we never advertise that we are typing.
            broadcastTyping(true)
            typingJob?.cancel()
            typingJob = viewModelScope.launch {
                delay(Constants.TYPING_TIMEOUT_MS)
                broadcastTyping(false)
            }
        }
    }

    private fun broadcastTyping(isTyping: Boolean) {
        if (conversationId.isBlank() || currentUserId.isBlank()) return
        viewModelScope.launch { messageRepository.setTyping(conversationId, currentUserId, isTyping) }
    }

    /**
     * The composer's primary action. In edit mode this commits the edit instead
     * of sending a new message, so one tap can never produce both.
     */
    fun send() {
        if (editing.value != null) {
            submitEdit()
            return
        }
        val text = draft.value.trim()
        if (text.isEmpty()) return
        val pendingReply = replyTo.value
        val replyId = pendingReply?.serverMessageId
        if (pendingReply != null && replyId == null) {
            error.value = "Wait until that message is sent before replying."
            return
        }
        draft.value = ""
        draftStore.clear(conversationId)
        replyTo.value = null
        typingJob?.cancel()
        broadcastTyping(false)
        viewModelScope.launch {
            try {
                if (privacyApi.routeTextRequest(conversationId, text)) {
                    notice.value = "Message request sent. Media and calls require acceptance and caller permission."
                    return@launch
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e !is java.io.IOException) {
                    // Restore the whole composer state, not just the text: the
                    // reply target was cleared above, and losing it silently
                    // turned a "reply" into a bare message on the next tap.
                    draft.value = text
                    draftStore.set(conversationId, text)
                    replyTo.value = pendingReply
                    error.value = "This message could not be sent. Check the recipient's message permissions and try again."
                    return@launch
                }
                // Existing offline outbox remains available; server enforcement
                // checks permissions again when the queued message is sent.
            }
            val session = authRepository.sessionFlow.value
            val result = messageRepository.sendText(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                text = text,
                replyToMessageId = replyId,
                // Resolve `@Name` against the loaded member list at send time.
                // The picker is only an autocomplete; the text is the source of
                // truth, so a mention typed by hand still notifies.
                mentions = extractMentions(
                    text = text,
                    members = state.value.mentionCandidates,
                ),
            )
            if (result is AppResult.Success && result.data.status == MessageStatus.PENDING) {
                // Keep the durable server outbox untouched. A nearby relay uses
                // the same clientMessageId, so the eventual server/realtime row
                // merges into this message rather than creating a second bubble.
                val nearby = nearbyMessageTransport.sendPendingText(result.data)
                if (nearby.isSuccess) {
                    notice.value = "Relayed over the nearby connection. Server synchronization is still pending."
                }
            }
            if (result is AppResult.Failure) {
                // The optimistic row was never created, so nothing is queued:
                // give the user their text (and reply target) back rather than
                // dropping it on the floor.
                if (draft.value.isBlank()) {
                    draft.value = text
                    draftStore.set(conversationId, text)
                    replyTo.value = pendingReply
                }
                error.value = result.error.toUserMessage()
            }
        }
    }

    val nearbyDiscoveredPeers: StateFlow<List<NearbyPeerDevice>> = nearbyMessageTransport.discoveredPeers
    val nearbyPairingQr: StateFlow<NearbyPairingQr?> = nearbyMessageTransport.pairingQr

    fun createNearbyPairingQr(transport: NearbyTransportKind) = viewModelScope.launch {
        nearbyMessageTransport.createPairingQr(conversationId, state.value.otherUserId, transport)
            .onFailure { notice.value = it.message ?: "Could not create nearby pairing code." }
    }

    fun consumeNearbyPairingQr(value: String) = viewModelScope.launch {
        nearbyMessageTransport.consumePairingQr(value, conversationId, state.value.otherUserId)
            .onSuccess {
                notice.value = "QR verified. Searching for the other phone…"
                nearbyMessageTransport.startDiscovery(NearbyTransportKind.BLUETOOTH)
                    .onFailure { notice.value = it.message ?: "Nearby device discovery failed." }
            }
            .onFailure { notice.value = it.message ?: "This nearby pairing code is invalid." }
    }

    fun startNearbyDiscovery(transport: NearbyTransportKind) = viewModelScope.launch {
        nearbyMessageTransport.startDiscovery(transport)
            .onFailure { notice.value = it.message ?: "Nearby device discovery failed." }
    }

    fun connectNearbyPeer(deviceId: String) = viewModelScope.launch {
        nearbyMessageTransport.connectToPeer(deviceId)
            .onFailure { notice.value = it.message ?: "Could not connect to nearby device." }
    }

    fun stopNearbyDiscovery() = viewModelScope.launch { nearbyMessageTransport.stopDiscovery() }

    fun confirmNearbyPeerIdentity() = viewModelScope.launch {
        nearbyMessageTransport.confirmPeerIdentity()
            .onFailure { notice.value = it.message ?: "Nearby identity confirmation failed." }
    }

    fun disconnectNearbyPeer() = viewModelScope.launch {
        nearbyMessageTransport.disconnect()
        notice.value = "Nearby connection closed."
    }

    /**
     * "Send later": queues the current draft for delivery at [scheduledAt] (epoch
     * millis). The row is written locally with status SCHEDULED and a durable
     * WorkManager job promotes it into the normal idempotent send path when due.
     */
    fun scheduleSend(scheduledAt: Long) {
        if (editing.value != null) {
            submitEdit()
            return
        }
        val text = draft.value.trim()
        if (text.isEmpty()) {
            notice.value = "Type a message before scheduling it."
            return
        }
        if (scheduledAt <= System.currentTimeMillis()) {
            notice.value = "Choose a future time for the scheduled message."
            return
        }
        draft.value = ""
        draftStore.clear(conversationId)
        replyTo.value = null
        typingJob?.cancel()
        broadcastTyping(false)
        viewModelScope.launch {
            try {
                val session = authRepository.sessionFlow.value
                when (
                    val result = messageRepository.scheduleMessage(
                        conversationId = conversationId,
                        senderId = currentUserId,
                        senderName = session?.displayName,
                        senderAvatar = myAvatar.value,
                        text = text,
                        scheduledAt = scheduledAt,
                    )
                ) {
                    is AppResult.Failure -> {
                        // Scheduling has no optimistic server/outbox row to recover
                        // from when persistence itself fails, so preserve the text.
                        if (draft.value.isBlank()) {
                            draft.value = text
                            draftStore.set(conversationId, text)
                        }
                        error.value = result.error.toUserMessage()
                    }
                    is AppResult.Success -> notice.value = "Message scheduled"
                    AppResult.Loading -> Unit
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                if (draft.value.isBlank()) {
                    draft.value = text
                    draftStore.set(conversationId, text)
                }
                error.value = "Couldn't schedule this message. Your draft was restored."
            }
        }
    }

    /** Cancels a message that is still waiting to be delivered at its scheduled time. */
    fun cancelScheduled(message: Message) {
        viewModelScope.launch {
            messageRepository.cancelScheduled(message.localId)
            notice.value = "Scheduled message cancelled"
        }
    }

    fun sendMedia(uri: Uri, kind: String, caption: String? = null, originalQuality: Boolean = false) {
        if (!beginMediaSend()) return
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value
            var resolved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { resolveUri(uri) } ?: run {
                error.value = "Couldn't read the selected file."
                return@launch
            }
            val type = when (kind) {
                "image" -> MessageType.IMAGE
                "video" -> MessageType.VIDEO
                "audio" -> MessageType.AUDIO
                else -> MessageType.FILE
            }

            // Images are compressed inside [MediaRepository] under an explicit
            // policy, and the per-type cap is applied to the *compressed* bytes,
            // so a large camera photo is no longer rejected before it has had a
            // chance to shrink. Every other type keeps original quality and is
            // bounded by size and duration here for an early, actionable error
            // (V3.0 Sprint B, checklist row #6).
            if (type != MessageType.IMAGE) {
                val limit = mediaUploadLimit(type)
                if (resolved.third > limit) {
                    error.value = "This ${mediaKindLabel(type)} is too large. " +
                        "Maximum size is ${mediaUploadLimitMb(type)} MB."
                    return@launch
                }
            }
            val compression = if (originalQuality) {
                MediaCompressionPolicy.ORIGINAL
            } else {
                MediaCompressionPolicy.HIGH
            }
            var durationMs: Long? = null
            if (type == MessageType.VIDEO || type == MessageType.AUDIO) {
                durationMs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mediaDuration(resolved.first) }
            }
            if (type == MessageType.VIDEO && (durationMs ?: 0L) > 10L * 60L * 1000L) {
                error.value = "This video is too long. Maximum duration is 10 minutes."
                return@launch
            }
            val result = mediaRepository.enqueueUpload(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                localPath = resolved.first,
                mime = resolved.second,
                size = resolved.third,
                type = type,
                durationMs = durationMs,
                caption = caption,
                compression = compression,
            )
            if (result is AppResult.Failure) error.value = result.error.toUserMessage()
        }
    }

    private var sendingViewOnce = false
    private var pendingViewOnce: Pair<String, String>? = null

    fun sendViewOnce(uri: Uri) {
        if (sendingViewOnce || !beginMediaSend()) return
        val owner = authRepository.sessionFlow.value?.userId ?: return
        sendingViewOnce = true
        val key = "$owner:$conversationId:$uri"
        val id = pendingViewOnce?.takeIf { it.first == key }?.second ?: java.util.UUID.randomUUID().toString()
        pendingViewOnce = key to id
        notice.value = "Sending view-once photo…"
        viewModelScope.launch {
            var bytes: ByteArray? = null
            try {
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                require(mime in setOf("image/jpeg", "image/png", "image/webp")) { "Choose a JPEG, PNG or WebP photo" }
                bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { app.gagachat.core.network.rest.ViewOncePhotoApi.readPhotoBytes(it) }
                } ?: error("Photo unavailable")
                viewOnceApi.send(owner, conversationId, id, mime, bytes ?: error("Photo unavailable"))
                if (owner == currentUserId) {
                    pendingViewOnce = null
                    notice.value = "View-once photo sent"
                    messageRepository.syncNewMessages(conversationId)
                }
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                if (owner == currentUserId) error.value = "Couldn't send view-once photo. Use one JPEG, PNG or WebP under 10 MB in a direct chat, then retry."
            } finally { bytes?.fill(0); sendingViewOnce = false }
        }
    }

    /**
     * F13: sends the reviewed photo selection as a single ordered album message.
     * Each photo is resolved and (if very large) compressed exactly like a single
     * image send, then queued together so the recipient sees one album bubble.
     */
    // ---- Stickers -----------------------------------------------------------

    private val _stickerPacks = kotlinx.coroutines.flow.MutableStateFlow<List<StickerPack>>(emptyList())
    val stickerPacks: kotlinx.coroutines.flow.StateFlow<List<StickerPack>> = _stickerPacks

    /** Recently-used sticker asset paths, most recent first. */
    val recentStickers: kotlinx.coroutines.flow.StateFlow<List<String>> = stickerStore.recents

    private var stickersLoaded = false

    /** Loads the bundled packs once; safe to call every time the tray opens. */
    fun loadStickers() {
        if (stickersLoaded) return
        stickersLoaded = true
        viewModelScope.launch {
            runCatching { stickerCatalog.packs() }.getOrNull()?.let { _stickerPacks.value = it }
        }
    }

    /**
     * Sends a bundled sticker as an IMAGE message flagged [Message.sticker].
     *
     * The asset is copied into the cache first because the upload pipeline works
     * on real files (and needs a stable path across a retry after process death).
     * Stickers are sent at ORIGINAL quality: they are already small, flat PNGs and
     * re-encoding them would only add JPEG artefacts around the transparent edges.
     */
    fun sendSticker(sticker: Sticker) {
        if (!beginMediaSend()) return
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value
            val copied = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val out = java.io.File(
                        context.cacheDir,
                        "gaga_sticker_${System.currentTimeMillis()}_${sticker.id}.png",
                    )
                    context.assets.open(sticker.assetPath).use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    }
                    out
                }.getOrNull()
            }
            if (copied == null) {
                error.value = "Couldn't load that sticker."
                return@launch
            }
            stickerStore.recordUse(sticker.assetPath)
            val result = mediaRepository.enqueueUpload(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                localPath = copied.absolutePath,
                mime = "image/png",
                size = copied.length(),
                type = MessageType.IMAGE,
                sticker = true,
                compression = MediaCompressionPolicy.ORIGINAL,
            )
            if (result is AppResult.Failure) error.value = result.error.toUserMessage()
        }
    }

    fun sendImageAlbum(uris: List<Uri>, caption: String?, originalQuality: Boolean = false) {
        if (uris.isEmpty()) return
        if (!beginMediaSend()) return
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value
            // Resolve every selected item before compression. The old mapNotNull
            // path silently sent a partial album when one provider URI was stale
            // or one photo exceeded the limit, which changed the user's reviewed
            // selection without telling them.
            val baseItems = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                uris.map { uri -> resolveUri(uri) }
            }
            if (baseItems.any { it == null }) {
                error.value = "One or more selected photos couldn't be read. Review the album and try again."
                return@launch
            }
            // Compression and the size cap both happen inside the repository, so
            // the reviewed selection is never silently dropped here.
            val resolved = baseItems.filterNotNull()
            val items = resolved.map { AlbumUploadItem(it.first, it.second, it.third) }
            val result = mediaRepository.enqueueAlbumUpload(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                items = items,
                caption = caption,
                compression = if (originalQuality) {
                    MediaCompressionPolicy.ORIGINAL
                } else {
                    MediaCompressionPolicy.HIGH
                },
            )
            if (result is AppResult.Failure) error.value = result.error.toUserMessage()
        }
    }

    /** True when enough time has passed since the last media send (anti double-tap). */
    private fun beginMediaSend(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastMediaSendAt < 700L) return false
        lastMediaSendAt = now
        return true
    }

    private fun mediaDuration(path: String): Long? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally { r.release() }
    }.getOrNull()

    /**
     * Starts a voice recording. Requires RECORD_AUDIO; the caller is responsible
     * for requesting it, but we re-check here so a revoked grant degrades to a
     * friendly notice instead of a crash.
     */
    fun startVoiceRecording() {
        if (recording.value.isActive) return
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notice.value = "Enable microphone permission to record voice messages."
            return
        }
        if (!voiceRecorder.start()) {
            notice.value = "Couldn't start recording. Close other apps using the mic."
            return
        }
        recording.value = RecordingState(isActive = true, elapsedMs = 0L)
        recordingTicker?.cancel()
        recordingTicker = viewModelScope.launch {
            val startedAt = System.currentTimeMillis()
            val levels = ArrayDeque<Float>()
            while (recording.value.isActive) {
                val level = voiceRecorder.currentAmplitude() ?: 0f
                levels.addLast(level)
                while (levels.size > MAX_RECORDING_LEVELS) levels.removeFirst()
                recording.value = recording.value.copy(
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    levels = levels.toList(),
                )
                delay(100)
            }
        }
    }

    /** Stops the active recording and uploads it as an AUDIO message. */
    fun stopVoiceRecordingAndSend() {
        if (!recording.value.isActive) return
        recordingTicker?.cancel()
        recordingTicker = null
        val clip = voiceRecorder.stop()
        recording.value = RecordingState()
        if (clip == null) {
            notice.value = "That recording was too short. Hold the mic a little longer."
            return
        }
        val (path, durationMs, size) = clip
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value
            val result = mediaRepository.enqueueUpload(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                localPath = path,
                mime = "audio/mp4",
                size = size,
                type = MessageType.AUDIO,
                durationMs = durationMs,
            )
            if (result is AppResult.Failure) error.value = result.error.toUserMessage()
        }
    }

    /** Aborts the active recording and discards the partial clip. */
    fun cancelVoiceRecording() {
        if (!recording.value.isActive) return
        recordingTicker?.cancel()
        recordingTicker = null
        voiceRecorder.cancel()
        recording.value = RecordingState()
    }

    // ---- reply / edit / delete / reactions / forward / contact ----

    fun setReplyTo(message: Message?) {
        replyTo.value = message
        if (message != null) editing.value = null
    }

    /** Begins editing an outgoing text message. */
    fun startEdit(message: Message) {
        if (message.senderId != currentUserId || message.isDeleted || message.type != MessageType.TEXT) return
        editing.value = message
        replyTo.value = null
        draft.value = message.text.orEmpty()
        draftStore.set(conversationId, message.text.orEmpty())
        selected.value = null
    }

    fun cancelEdit() {
        editing.value = null
        draft.value = ""
        draftStore.clear(conversationId)
    }

    private fun submitEdit() {
        val target = editing.value ?: return
        val text = draft.value.trim()
        if (text.isEmpty()) return
        draft.value = ""
        draftStore.clear(conversationId)
        editing.value = null
        viewModelScope.launch {
            when (val result = messageRepository.editMessage(target.localId, text)) {
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                else -> Unit
            }
        }
    }

    /** Deletes a message for everyone (tombstone rendering on both sides). */
    fun deleteMessage(message: Message) {
        selected.value = null
        if (editing.value?.localId == message.localId) cancelEdit()
        viewModelScope.launch {
            when (val result = messageRepository.deleteMessage(message.localId)) {
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                else -> Unit
            }
        }
    }

    /** Pins a synced message for all conversation participants. */
    fun pinMessage(message: Message) {
        selected.value = null
        viewModelScope.launch {
            when (val result = messageRepository.pinMessage(message.localId)) {
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                else -> notice.value = "Message pinned for everyone"
            }
        }
    }

    /** Removes a shared conversation pin without deleting the message. */
    fun unpinMessage(message: Message) {
        selected.value = null
        viewModelScope.launch {
            when (val result = messageRepository.unpinMessage(message.localId)) {
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                else -> notice.value = "Message unpinned"
            }
        }
    }

    /** Hides a message on this device only ("delete for me"); the peer keeps their copy. */
    fun deleteForMe(message: Message) {
        selected.value = null
        if (editing.value?.localId == message.localId) cancelEdit()
        viewModelScope.launch {
            messageRepository.deleteForMe(message.localId)
        }
    }

    /** Clears every locally-cached message for this conversation ("clear chat"). */
    fun clearChat() {
        viewModelScope.launch {
            messageRepository.clearConversation(conversationId)
            notice.value = "Chat cleared"
        }
    }

    /** Mutes or unmutes notifications for this conversation. */
    fun toggleMute() {
        val muted = !state.value.isMuted
        viewModelScope.launch {
            try {
                conversationRepository.setMuted(conversationId, muted)
                notice.value = if (muted) "Notifications muted" else "Notifications unmuted"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                notice.value = "Couldn't save notification settings. Check your connection and retry."
            }
        }
    }

    /** Adds or removes the current user's [emoji] reaction on [message]. */
    fun toggleReaction(message: Message, emoji: String) {
        selected.value = null
        viewModelScope.launch {
            messageRepository.toggleReaction(message.localId, emoji, currentUserId)
        }
    }

    /** Forwards [message] into the current conversation as a new message. */
    fun forwardMessage(message: Message) {
        selected.value = null
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value ?: return@launch
            val result = messageRepository.forwardMessage(
                source = message, conversationId = conversationId, senderId = session.userId,
                senderName = session.displayName, senderAvatar = myAvatar.value,
            )
            if (session.userId == currentUserId) notice.value = when (result) {
                is AppResult.Success -> "Attachment added to the send queue"
                else -> "Couldn't send this attachment. Check your connection and try again."
            }
        }
    }

    /** Shares a contact card (name + optional phone) into the conversation. */
    fun shareContact(contactName: String, contactPhone: String?, contactUserId: String? = null, contactAvatar: String? = null) {
        if (contactName.isBlank()) return
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value ?: return@launch
            if (session.userId.isBlank()) return@launch
            val result = messageRepository.sendContact(
                conversationId = conversationId,
                senderId = session.userId,
                senderName = session.displayName,
                senderAvatar = myAvatar.value,
                contactName = contactName,
                contactPhone = contactPhone,
                contactUserId = contactUserId,
                contactAvatar = contactAvatar,
            )
            if (session.userId == currentUserId) when (result) {
                is AppResult.Success -> notice.value = "Contact card added to the send queue"
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                AppResult.Loading -> Unit
            }
        }
    }

    private val _sharedContactAction = MutableStateFlow(SharedContactActionState())
    val sharedContactAction = _sharedContactAction.asStateFlow()

    fun prepareSharedContact(message: Message) {
        val id = message.sharedContactAccountId
        _sharedContactAction.value = SharedContactActionState(
            accountId = id, isFriend = friendsRepository.friends.value.any { it.user.id == id },
            requestSent = friendsRepository.outgoingRequests.value.any { it.toUserId == id },
        )
    }

    fun addSharedContact(message: Message) {
        val id = message.sharedContactAccountId ?: return
        val owner = currentUserId
        if (owner.isBlank() || id == owner || _sharedContactAction.value.let { it.isBusy || it.isFriend || it.requestSent }) return
        _sharedContactAction.value = SharedContactActionState(accountId = id, isBusy = true)
        viewModelScope.launch {
            val resultState = try {
                val alreadyFriend = friendsRepository.isFriend(id)
                if (owner != currentUserId) return@launch
                if (alreadyFriend) SharedContactActionState(accountId = id, isFriend = true)
                else when (val result = friendsRepository.sendRequest(id)) {
                    is AppResult.Success -> SharedContactActionState(accountId = id, requestSent = true)
                    is AppResult.Failure -> SharedContactActionState(accountId = id, message = result.error.toUserMessage())
                    AppResult.Loading -> SharedContactActionState(accountId = id)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) {
                SharedContactActionState(accountId = id, message = "Couldn't send the request. Please try again.")
            }
            if (owner == currentUserId && _sharedContactAction.value.accountId == id) _sharedContactAction.value = resultState
        }
    }

    fun selectMessage(message: Message?) {
        selected.value = message
    }

    // ---- moderation ----

    /** Blocks the other participant and surfaces a confirmation notice. */
    fun blockUser() {
        val target = state.value.otherUserId
        if (target.isBlank()) {
            notice.value = "Couldn't resolve this contact to block."
            return
        }
        viewModelScope.launch {
            when (val result = blockRepository.block(target)) {
                is AppResult.Success -> notice.value = "This user has been blocked."
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                AppResult.Loading -> Unit
            }
        }
    }

    /** Removes the other participant from the caller's friend list. */
    fun removeFriend() {
        val target = state.value.otherUserId
        if (target.isBlank()) {
            notice.value = "Couldn't resolve this contact to remove."
            return
        }
        viewModelScope.launch {
            when (val result = friendsRepository.removeFriend(target)) {
                is AppResult.Success -> notice.value = "Removed from your friends."
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                AppResult.Loading -> Unit
            }
        }
    }

    /**
     * F21: captures the device's current (or most recent) location and stages it
     * for confirmation. The user sees a preview with the fix's age and accuracy
     * and must tap "Send" before anything leaves the device — a stale or very
     * coarse fix is a privacy risk, so we never send silently.
     */
    fun shareLocation() {
        viewModelScope.launch {
            val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
                notice.value = "Enable location permission to share your location."
                return@launch
            }
            val location = acquireLocation()
            if (location == null) {
                notice.value = "No recent location fix. Turn on Location and try again."
                return@launch
            }
            _pendingLocation.value = LocationPreview(
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                ageMillis = (System.currentTimeMillis() - location.time).coerceAtLeast(0L),
                provider = location.provider,
            )
        }
    }

    /**
     * Reacquires a fresh device fix while the location picker is open. The
     * selected custom pin is reset to the newly confirmed device position.
     */
    fun refreshLocationPreview() {
        if (_isRefreshingLocation.value) return
        viewModelScope.launch {
            if (_pendingLocation.value == null) return@launch
            _isRefreshingLocation.value = true
            try {
                val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
                    notice.value = "Enable location permission to refresh your position."
                    return@launch
                }
                val location = acquireLocation()
                if (location == null) {
                    notice.value = "Could not get a fresh location. Check GPS or network and try again."
                    return@launch
                }
                if (_pendingLocation.value != null) {
                    _pendingLocation.value = LocationPreview(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                        ageMillis = (System.currentTimeMillis() - location.time).coerceAtLeast(0L),
                        provider = location.provider,
                    )
                }
            } finally {
                _isRefreshingLocation.value = false
            }
        }
    }

    /** F21: user confirmed the staged fix — send it as a LOCATION message. */
    fun confirmShareLocation(latitude: Double, longitude: Double) {
        val preview = _pendingLocation.value ?: return
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -85.0511..85.0511 || longitude !in -180.0..180.0
        ) {
            error.value = "Invalid map location."
            return
        }
        _pendingLocation.value = null
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value
            val result = messageRepository.sendLocation(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                latitude = latitude,
                longitude = longitude,
            )
            if (result is AppResult.Failure) error.value = result.error.toUserMessage()
        }
    }

    /** F21: user dismissed the confirmation sheet without sharing. */
    fun dismissLocationPreview() {
        _pendingLocation.value = null
    }

    /**
     * Saves a pin to the current account's private favourites. Favourites are
     * local-only: nothing is uploaded and no background tracking is started.
     */
    fun saveLocationFavourite(label: String, detail: String, latitude: Double, longitude: Double) {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -85.0511..85.0511 || longitude !in -180.0..180.0
        ) {
            error.value = "Invalid map location."
            return
        }
        viewModelScope.launch {
            val saved = savedPlacesRepository.save(label, detail, latitude, longitude)
            notice.value = if (saved != null) "Saved to your places." else "Sign in to save places."
        }
    }

    /** Removes a favourite by id; scoped to the current account. */
    fun deleteLocationFavourite(id: String) {
        viewModelScope.launch {
            savedPlacesRepository.delete(id)
            notice.value = "Removed from your places."
        }
    }

    /**
     * Spec area 13: lazily resolves a rich preview for a URL found in a text
     * message. The result is cached (process-wide, in the repository) and the
     * in-flight set dedupes repeated requests from recomposition.
     */
    fun requestLinkPreview(url: String) {
        // `chats.linkPreviews` off → never resolve or render a rich preview.
        if (!linkPreviewsEnabled.value) return
        if (url.isBlank()) return
        if (_linkPreviews.value.containsKey(url)) return
        if (!requestedPreviews.add(url)) return
        viewModelScope.launch {
            val preview = runCatching { linkPreviewRepository.preview(url) }.getOrNull()
            if (preview != null) {
                _linkPreviews.update { it + (url to preview) }
            }
        }
    }

    /**
     * F25: creates a poll. A valid poll needs a non-blank question and at least
     * two distinct options; duplicates and blanks are dropped and the list is
     * capped at ten so the bubble stays readable.
     */
    fun sendPoll(question: String, options: List<String>) {
        val q = question.trim()
        val clean = options.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(10)
        if (q.isEmpty() || clean.size < 2) {
            notice.value = "A poll needs a question and at least two options."
            return
        }
        viewModelScope.launch {
            val session = authRepository.sessionFlow.value
            val result = messageRepository.sendPoll(
                conversationId = conversationId,
                senderId = currentUserId,
                senderName = session?.displayName,
                senderAvatar = myAvatar.value,
                question = q,
                options = clean,
            )
            if (result is AppResult.Failure) error.value = result.error.toUserMessage()
        }
    }

    /** F25: records the current user's single-choice vote on a poll. */
    fun votePoll(message: Message, optionIndex: Int) {
        viewModelScope.launch {
            messageRepository.votePoll(message.localId, optionIndex, currentUserId)
        }
    }

    /**
     * F21b: starts a live-location share that expires after [durationMillis]. The
     * first fix uses the same privacy gate as a static share; subsequent fixes are
     * pushed every 30s while the share stays active so the recipient sees a moving
     * pin, and the share auto-stops once [expiresAt] passes.
     */
    fun shareLiveLocation(durationMillis: Long) {
        viewModelScope.launch {
            val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
                notice.value = "Enable location permission to share your location."
                return@launch
            }
            val location = acquireLocation()
            if (location == null) {
                notice.value = "No recent location fix. Turn on Location and try again."
                return@launch
            }
            if (durationMillis !in setOf(15L * 60_000, 60L * 60_000, 8L * 60 * 60_000)) {
                notice.value = "Choose a supported live location duration."
                return@launch
            }
            val session = authRepository.sessionFlow.value
            val expiresAt = System.currentTimeMillis() + durationMillis
            when (
                val result = messageRepository.sendLiveLocation(
                    conversationId = conversationId,
                    senderId = currentUserId,
                    senderName = session?.displayName,
                    senderAvatar = myAvatar.value,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    expiresAt = expiresAt,
                )
            ) {
                is AppResult.Success -> {
                    // Start while the chat is visible so Android's while-in-use
                    // location permission rules are satisfied. The service owns
                    // updates after this ViewModel or screen is destroyed.
                    runCatching {
                        ContextCompat.startForegroundService(
                            context,
                            LiveLocationService.startIntent(
                                context,
                                result.data.localId,
                                currentUserId,
                                expiresAt,
                            ),
                        )
                    }.onFailure {
                        viewModelScope.launch {
                            runCatching { messageRepository.stopLiveLocation(result.data.localId) }
                        }
                        error.value = "Could not start live location. Please try again while GaGa is open."
                    }
                }
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                AppResult.Loading -> Unit
            }
        }
    }

    /**
     * Live updates are owned by LiveLocationService, not by screen visibility.
     * Kept as a compatibility hook for existing screen callers; navigating away
     * must never pause an explicitly active share.
     */
    fun onChatScreenVisibilityChanged(visible: Boolean) = Unit

    /** F21b: stops an active live-location share early. */
    fun stopLiveLocation(message: Message) {
        // The service is the single writer for ending a share: it owns the
        // notification, the GPS listener and the server acknowledgement, and it
        // ends the share even when it is not the process that started it. Writing
        // here as well would race two metadata updates and, while the initial
        // share is still queued, throw from inside viewModelScope.
        val handedOff = runCatching {
            context.startService(LiveLocationService.stopIntent(context, message.localId))
        }.isSuccess
        if (!handedOff) {
            viewModelScope.launch {
                runCatching { messageRepository.stopLiveLocation(message.localId) }
            }
        }
    }

    /**
     * Returns a location fix, preferring a fresh one. On API 30+ we ask the
     * platform for a single current fix (short timeout); if that fails or is
     * unavailable we fall back to the most recent cached fix across providers.
     */
    private suspend fun acquireLocation(): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val hasFinePermission =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        // Do not request GPS with coarse-only permission. Prefer GPS outdoors
        // when fine access is granted, then fall back to the faster network fix.
        val preferredProviders = buildList {
            if (hasFinePermission) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        val providers = preferredProviders
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
            .ifEmpty { preferredProviders }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val fresh = withTimeoutOrNull(8_000L) {
                for (provider in providers) {
                    val providerFix = withTimeoutOrNull(4_000L) {
                        suspendCancellableCoroutine { cont ->
                            val cancellationSignal = CancellationSignal()
                            cont.invokeOnCancellation { cancellationSignal.cancel() }
                            val consumer = Consumer<Location> { loc ->
                                if (cont.isActive) cont.resume(loc)
                            }
                            try {
                                manager.getCurrentLocation(
                                    provider,
                                    cancellationSignal,
                                    context.mainExecutor,
                                    consumer,
                                )
                            } catch (_: SecurityException) {
                                if (cont.isActive) cont.resume(null)
                            } catch (_: IllegalArgumentException) {
                                if (cont.isActive) cont.resume(null)
                            }
                        }
                    }
                    if (providerFix != null && isUsableSharedLocationFix(
                            providerFix.latitude,
                            providerFix.longitude,
                            providerFix.time,
                            System.currentTimeMillis(),
                        )
                    ) return@withTimeoutOrNull providerFix
                }
                null
            }
            if (fresh != null) return fresh
        }

        // Android may cache fixes from hours or days ago. A recent-location
        // confirmation must never quietly send such a fix as the user's position.
        val now = System.currentTimeMillis()
        return providers
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .filter { isUsableSharedLocationFix(it.latitude, it.longitude, it.time, now) }
            .maxByOrNull { it.time }
    }

    /** Toggles the in-chat message search bar. */
    fun toggleSearch() {
        isSearching.update { !it }
        if (!isSearching.value) {
            searchQuery.value = ""
            searchResults.value = emptyList()
            searchJob?.cancel()
        }
    }

    /**
     * F22: debounced server-side search. Local matches render instantly; the
     * server query then backfills hits from the rest of the history.
     */
    fun onSearchQueryChange(value: String) {
        searchQuery.value = value
        searchJob?.cancel()
        val q = value.trim()
        if (q.isEmpty()) {
            searchResults.value = emptyList()
            return
        }
        searchJob = viewModelScope.launch {
            delay(300)
            when (val result = messageRepository.searchMessages(conversationId, q)) {
                is AppResult.Success -> searchResults.value = result.data
                // Search is best-effort: on failure the local matches still show.
                is AppResult.Failure -> Unit
                AppResult.Loading -> Unit
            }
        }
    }

    /** Records a report against the other participant for moderation review. */
    fun reportUser() {
        notice.value = "Open Chat Info to select a reason and submit a report."
    }

    /** Surfaces a transient notice for an overflow-menu entry that isn't wired yet. */
    fun showNotice(label: String) {
        notice.value = label
    }

    /** Applies a wallpaper only to this signed-in user's current chat. */
    fun selectChatBackground(background: ChatBackground) {
        viewModelScope.launch { settingsPreferences.setConversationChatBackground(conversationId, background) }
    }

    /** Revert this chat to the global wallpaper without changing any other chat. */
    fun useGlobalChatBackground() {
        viewModelScope.launch { settingsPreferences.clearConversationChatBackground(conversationId) }
    }

    /** Explicit action: change the wallpaper default for all chats. */
    fun selectGlobalChatBackground(background: ChatBackground) {
        viewModelScope.launch { settingsPreferences.setChatBackground(background) }
    }

    /**
     * Copies a content:// Uri into app cache and returns (path, mime, size).
     *
     * The cache filename is made unique (timestamp + random suffix) so selecting
     * several photos for one album — or sending two attachments in the same
     * millisecond — can never overwrite an earlier copy. Colliding names were a
     * real cause of "wrong photo / photo not sending": the second write clobbered
     * the first file before its upload had started.
     */
    private fun resolveUri(uri: Uri): Triple<String, String, Long>? = runCatching {
        val resolver = context.contentResolver
        val mime = (resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: guessMime(uri)).lowercase()
        val ext = extensionFor(mime, uri)
        val unique = "${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}"
        val target = java.io.File(context.cacheDir, "upload_$unique.$ext")
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        if (!target.exists() || target.length() == 0L) {
            target.delete()
            return null
        }
        Triple(target.absolutePath, mime, target.length())
    }.getOrNull()

    /**
     * Best-effort MIME guess from the Uri path/extension when the provider is
     * silent. Delegates to [MediaFileTypes] so the picker and the upload queue
     * can never disagree about what a file is.
     */
    private fun guessMime(uri: Uri): String =
        MediaFileTypes.mimeForFileName(uri.lastPathSegment ?: uri.toString())

    /**
     * Maps a MIME type to a storage-friendly file extension (never blank).
     * Delegates to [MediaFileTypes]: the old local copy produced `jpeg`,
     * `quicktime` and `mpeg` for perfectly ordinary media.
     */
    private fun extensionFor(mime: String, uri: Uri): String =
        MediaFileTypes.extensionForMime(mime, uri.lastPathSegment)

    fun loadOlder() {
        if (loadingOlder.value || !hasMoreOlder.value) return
        // The cursor must come from a *server* timestamp. `sortTimestamp` falls
        // back to the device clock for messages that never reached the server, so
        // using it here let one old unsent message (an offline draft from three
        // days ago, or a device with a skewed clock) push the cursor days into the
        // past and silently skip every message in between.
        val oldestServerTimestamp = state.value.messages
            .mapNotNull { it.createdAtServer }
            .minOrNull()
        if (oldestServerTimestamp == null) {
            // Nothing loaded carries a server timestamp, so there is no older
            // server page to ask for. Stop paging instead of retrying forever.
            if (state.value.messages.isNotEmpty()) hasMoreOlder.value = false
            return
        }
        loadingOlder.value = true
        viewModelScope.launch {
            try {
                when (val result = messageRepository.loadOlder(conversationId, oldestServerTimestamp)) {
                    is AppResult.Success -> {
                        messageLimit.value += result.data.size
                        if (result.data.size < Constants.MESSAGE_PAGE_SIZE) hasMoreOlder.value = false
                    }
                    is AppResult.Failure -> error.value = result.error.toUserMessage()
                    AppResult.Loading -> Unit
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                error.value = "Couldn't load older messages. Pull up again to retry."
            } finally {
                loadingOlder.value = false
            }
        }
    }

    fun retry(message: Message) {
        viewModelScope.launch {
            if (message.type in setOf(MessageType.IMAGE, MessageType.VIDEO, MessageType.AUDIO, MessageType.FILE) &&
                message.mediaUrl.isNullOrBlank()
            ) {
                val restored = mediaRepository.retryFailedUpload(message.clientMessageId ?: message.localId)
                if (!restored) {
                    error.value = "This attachment cannot be retried. Select the file again to resend it."
                } else {
                    notice.value = "Retrying attachment upload…"
                }
                return@launch
            }
            when (val result = messageRepository.retry(message.localId)) {
                is AppResult.Failure -> error.value = result.error.toUserMessage()
                else -> Unit
            }
            // If this was a media message, nudge the upload queue immediately so a
            // stuck "Preparing…" bubble recovers without waiting on WorkManager.
            launch {
                try {
                    mediaRepository.processQueue()
                } catch (t: kotlinx.coroutines.CancellationException) {
                    throw t
                } catch (_: Throwable) {
                    // Best-effort; the durable WorkManager job retries.
                }
            }
        }
    }

    fun consumeError() = error.update { null }

    fun consumeNotice() = notice.update { null }

    override fun onCleared() {
        recordingTicker?.cancel()
        typingJob?.cancel()
        searchJob?.cancel()
        // A live-location share runs a 30s update loop for the lifetime of the
        // share (up to hours). Without cancelling it here the loop kept running
        // after the screen was destroyed, holding the ViewModel and repeatedly
        // hitting the location provider until the share expired.
        liveLocationJob?.cancel()
        liveLocationJob = null
        voiceRecorder.cancel()
        super.onCleared()
    }

    /**
     * Header subtitle. This must NEVER repeat the peer's name (the title
     * already shows it) — it communicates presence instead:
     *   - groups/channels  -> "N members"
     *   - online/away/busy -> the presence word
     *   - offline          -> "last seen …" when known, else "Offline"
     * The "typing…" state is layered on top in the screen.
     */
    private fun presenceSubtitle(
        conversation: Conversation?,
        otherUser: User?,
        currentUserId: String,
    ): String? {
        if (conversation == null) return null
        if (conversation.type != ConversationType.DIRECT) {
            val count = conversation.members.size
            return if (count > 0) "$count members" else null
        }
        // Direct chat: presence of the other participant.
        if (conversation.otherMember(currentUserId) == null) return null
        return when (otherUser?.status) {
            UserStatus.ONLINE -> "Online"
            UserStatus.AWAY -> "Away"
            UserStatus.BUSY -> "Busy"
            else -> otherUser?.lastSeen?.let { TimeFormat.lastSeen(it) } ?: "Offline"
        }
    }
}
