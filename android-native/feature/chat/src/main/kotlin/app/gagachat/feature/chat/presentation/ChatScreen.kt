package app.gagachat.feature.chat.presentation

import android.Manifest
import android.os.Build
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.ShareLocation
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.ui.geometry.Rect
import app.gagachat.feature.chat.presentation.components.StickerTray
import app.gagachat.feature.chat.presentation.components.MessageActionsPopup
import app.gagachat.feature.chat.presentation.components.MessageActionGrid
import app.gagachat.feature.chat.presentation.components.MessageMenuAction
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.gagachat.core.data.preferences.ChatBackground
import app.gagachat.core.model.ConversationMember
import app.gagachat.core.model.LinkPreview
import app.gagachat.core.model.Message
import app.gagachat.core.model.MessageStatus
import app.gagachat.core.data.repository.NearbyTransportSessionState
import app.gagachat.core.data.repository.NearbyTransportKind
import app.gagachat.core.data.repository.NearbyPeerDevice
import app.gagachat.core.data.repository.NearbyPairingQr
import app.gagachat.core.ui.component.GagaQrCode
import app.gagachat.feature.qr.QrCameraScanner
import app.gagachat.core.model.MessageType
import app.gagachat.core.ui.component.GagaEmptyState
import app.gagachat.core.ui.component.MessengerChatBackdrop
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.feature.chat.presentation.components.DateSeparator
import app.gagachat.feature.chat.presentation.components.DocumentOpenOverlay
import app.gagachat.feature.chat.presentation.components.DocumentSaveOverlay
import app.gagachat.feature.chat.presentation.components.ForwardPickerSheet
import app.gagachat.feature.chat.presentation.components.LocationPreviewDialog
import app.gagachat.feature.chat.presentation.components.LiveLocationDurationDialog
import app.gagachat.feature.chat.presentation.components.MediaReviewSheet
import app.gagachat.feature.chat.presentation.components.MediaViewerOverlay
import app.gagachat.feature.chat.presentation.components.AttachmentBrowserSheet
import app.gagachat.feature.chat.presentation.components.DocumentScanReviewDialog
import app.gagachat.feature.chat.presentation.components.rememberDocumentScanner
import app.gagachat.feature.chat.presentation.components.ViewOncePhotoDialog
import app.gagachat.feature.chat.presentation.components.GaGaContactPickerSheet
import app.gagachat.feature.chat.presentation.components.FileReviewDialog
import app.gagachat.feature.chat.presentation.components.VideoReviewSheet
import app.gagachat.feature.chat.presentation.components.MessageBubble
import app.gagachat.feature.chat.presentation.components.PollComposerDialog
import app.gagachat.feature.chat.presentation.components.ScheduleMessageDialog
import app.gagachat.feature.chat.presentation.components.SplitBillDialog
import app.gagachat.feature.chat.presentation.components.TranslateDialog
import app.gagachat.feature.chat.presentation.components.MessageComposer
import app.gagachat.feature.chat.presentation.components.TypingIndicator
import app.gagachat.feature.chat.presentation.components.PickedContact
import app.gagachat.feature.chat.presentation.components.ContactCardConfirmDialog
import app.gagachat.feature.chat.presentation.components.rememberContactPicker
import app.gagachat.feature.chat.presentation.components.rememberDocumentOpener
import app.gagachat.feature.chat.presentation.components.rememberDocumentSaver
import app.gagachat.feature.chat.presentation.components.rememberMediaPicker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class ScannedChatDocument(
    val pdfUri: Uri,
    val pageCount: Int,
    val pageImages: List<Uri>,
)

private val mapUrlRegex = Regex("""(?i)https?://(?:www\.)?(?:maps\.google\.[^/]+|google\.[^/]+/maps|maps\.app\.goo\.gl)/\S+""")
private val coordinateRegex = Regex("""(?<!\d)(-?(?:[0-8]?\d(?:\.\d+)?|90(?:\.0+)?))\s*,\s*(-?(?:1[0-7]\d(?:\.\d+)?|[0-9]?\d(?:\.\d+)?|180(?:\.0+)?))(?!\d)""")

private fun messageLocationUrl(message: Message): String? {
    val lat = message.latitude
    val lng = message.longitude
    if (lat != null && lng != null) return "https://www.google.com/maps/search/?api=1&query=$lat,$lng"
    mapUrlRegex.find(message.text.orEmpty())?.value?.let { return it }
    coordinateRegex.find(message.text.orEmpty())?.let { match ->
        return "https://www.google.com/maps/search/?api=1&query=${match.groupValues[1]},${match.groupValues[2]}"
    }
    return null
}

private fun openMessageLocation(context: android.content.Context, message: Message) {
    val url = messageLocationUrl(message) ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private fun shareMessageLocation(context: android.content.Context, message: Message) {
    val url = messageLocationUrl(message) ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, url)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "Share location")) }
}

private fun locationPlanText(message: Message): String =
    messageLocationUrl(message)?.let { "Location plan: $it" } ?: "Location plan"

/** Conservative, optional hint only. No dates, tasks, or notifications are created here. */
internal fun looksLikeAPlan(text: String): Boolean {
    if (text.length !in 4..1200) return false
    return Regex("""(?i)\b(tomorrow|meeting|appointment|class at|at \d{1,2}(?::\d{2})?\s*(?:am|pm))\b""").containsMatchIn(text)
}

@Composable
private fun ChatPlanSuggestion(
    onCreateEvent: () -> Unit,
    onRemind: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CalendarMonth, contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Turn this message into a plan?",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss plan suggestion")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCreateEvent) { Text("Create event") }
                TextButton(onClick = onRemind) { Text("Set reminder") }
            }
        }
    }
}

private val QuickReactions = listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE4F")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoute(
    onNavigateBack: () -> Unit,
    onStartCall: (conversationId: String, isVideo: Boolean) -> Unit,
    onOpenProfile: (userId: String) -> Unit,
    onOpenChatInfo: (conversationId: String) -> Unit,
    onDailyAction: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    onTransferCoins: () -> Unit = {},
    onOpenPaymentHistory: () -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onChatScreenVisibilityChanged(true)
                Lifecycle.Event.ON_STOP -> viewModel.onChatScreenVisibilityChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.onChatScreenVisibilityChanged(
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
        )
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onChatScreenVisibilityChanged(false)
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pendingLocation by viewModel.pendingLocation.collectAsStateWithLifecycle()
    val isRefreshingLocation by viewModel.isRefreshingLocation.collectAsStateWithLifecycle()
    val savedPlaces by viewModel.savedPlaces.collectAsStateWithLifecycle()
    val linkPreviews by viewModel.linkPreviews.collectAsStateWithLifecycle()
    val stickerPacks by viewModel.stickerPacks.collectAsStateWithLifecycle()
    val recentStickers by viewModel.recentStickers.collectAsStateWithLifecycle()
    val enterToSend by viewModel.enterToSend.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    // F10/F13: photos staged for the review/reorder/caption step before sending.
    var reviewUris by remember { mutableStateOf<List<Uri>?>(null) }
    // A picked video is staged for a preview/caption step before upload.
    var videoReviewUri by remember { mutableStateOf<Uri?>(null) }
    var pendingFileReview by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var scannedDocument by remember { mutableStateOf<ScannedChatDocument?>(null) }
    var translateDraftOpen by remember { mutableStateOf(false) }
    var showFileBrowser by remember { mutableStateOf(false) }
    var showGaGaContacts by remember { mutableStateOf(false) }
    var showNearbyPairing by remember { mutableStateOf(false) }
    val nearbyPeers by viewModel.nearbyDiscoveredPeers.collectAsStateWithLifecycle()
    val nearbyPairingQr by viewModel.nearbyPairingQr.collectAsStateWithLifecycle()
    val mediaPicker = rememberMediaPicker(
        onImagesPicked = { uris ->
            if (uris.isNotEmpty()) reviewUris = uris
        },
        onVideoPicked = { videoReviewUri = it },
        onFilePicked = { pendingFileReview = it to "file" },
        onAudioPicked = { pendingFileReview = it to "audio" },
        onCameraPhotoPicked = { reviewUris = listOf(it) },
    )
    var selectedContactCard by remember { mutableStateOf<Message?>(null) }
    val sharedContactAction by viewModel.sharedContactAction.collectAsStateWithLifecycle()
    var pendingContactCard by remember { mutableStateOf<PickedContact?>(null) }
    val contactPicker = rememberContactPicker(
        onContactPicked = { pendingContactCard = it },
    )
    val context = LocalContext.current
    val launchDocumentScanner = rememberDocumentScanner(
        onScanned = { pdfUri, pageCount, pageImages ->
            scope.launch {
                // Treat the PDF and page images as one scan transaction. Silently
                // dropping an unreadable page would produce incomplete OCR while
                // still presenting the scan as complete.
                val stagedFiles = mutableListOf<java.io.File>()
                val stable = runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        fun copyToCache(uri: Uri, prefix: String, suffix: String): Uri {
                            val file = java.io.File.createTempFile(prefix, suffix, context.cacheDir)
                            stagedFiles += file
                            return try {
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    file.outputStream().use { output -> input.copyTo(output) }
                                } ?: error("Scanned file is unavailable")
                                Uri.fromFile(file)
                            } catch (failure: Exception) {
                                file.delete()
                                throw failure
                            }
                        }
                        val pdf = copyToCache(pdfUri, "gaga-scan-", ".pdf")
                        val pages = pageImages.map { uri ->
                            copyToCache(uri, "gaga-scan-page-", ".jpg")
                        }
                        pdf to pages
                    }
                }
                stable.onSuccess { (pdf, pages) ->
                    scannedDocument = ScannedChatDocument(pdf, pageCount, pages)
                    snackbarHostState.showSnackbar(
                        if (pages.isEmpty()) "Scanned PDF is ready. Page text extraction is unavailable for this scan."
                        else "Scanned $pageCount page(s). Review text or send the PDF.",
                    )
                }.onFailure {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                        stagedFiles.forEach { it.delete() }
                    }
                    snackbarHostState.showSnackbar("Couldn't prepare every scanned page. No partial scan was kept; please scan again.")
                }
            }
        },
        onError = { message ->
            showFileBrowser = true
            scope.launch { snackbarHostState.showSnackbar(message) }
        },
    )
    LaunchedEffect(context) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val expiry = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
            context.cacheDir.listFiles()?.filter { file ->
                (file.name.startsWith("gaga-scan-") || file.name.startsWith("gaga-scan-page-") || file.name.startsWith("gaga-translated-")) &&
                    file.lastModified() < expiry
            }?.forEach { it.delete() }
        }
    }
    val documentOpener = rememberDocumentOpener()
    val documentSaver = rememberDocumentSaver()
    var viewerMessage by remember { mutableStateOf<Message?>(null) }
    var viewerInitiallyMuted by remember { mutableStateOf(false) }
    var messageActionAnchor by remember { mutableStateOf<Rect?>(null) }
    var viewOnceMessage by remember { mutableStateOf<Message?>(null) }
    var forwardingMessage by remember { mutableStateOf<Message?>(null) }
    var showBackgroundPicker by remember { mutableStateOf(false) }
    var showPollComposer by remember { mutableStateOf(false) }
    var showStickerTray by remember { mutableStateOf(false) }
    var pollSeedQuestion by remember { mutableStateOf("") }
    var splitSourceMessage by remember { mutableStateOf<Message?>(null) }
    // Opened from the composer's "Money" section, where there is no source
    // message; the split is created against the conversation itself.
    var showSplitBillFromMenu by remember { mutableStateOf(false) }
    var translateSourceMessage by remember { mutableStateOf<Message?>(null) }
    var showLiveLocationPicker by remember { mutableStateOf(false) }
    var showSchedulePicker by remember { mutableStateOf(false) }
    // Multi-select + message-info state (P1): long-pressing a message can enter a
    // selection mode, and "Message info" opens a detail dialog.
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var infoMessage by remember { mutableStateOf<Message?>(null) }
    // Local id of the bubble briefly highlighted after a jump-to-message.
    var highlightedLocalId by remember { mutableStateOf<String?>(null) }
    var dismissedPlanMessageId by remember { mutableStateOf<String?>(null) }
    // Requests RECORD_AUDIO the first time the mic is tapped, then starts the
    // recording. If the user denies, the ViewModel surfaces an actionable notice.
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.startVoiceRecording()
        else viewModel.showNotice("Microphone permission is needed to record a voice message.")
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) mediaPicker.takePhoto()
        else viewModel.showNotice("Camera permission is needed to take a photo.")
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) viewModel.shareLocation()
        else viewModel.showNotice("Location permission is needed to share your location.")
    }
    // F21b: after the permission grant we open the duration picker rather than
    // sending immediately, so the user chooses how long to share.
    val liveLocationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.any { it }) showLiveLocationPicker = true
        else viewModel.showNotice("Location permission is needed to share your location.")
    }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeError()
        }
    }

    LaunchedEffect(state.noticeMessage) {
        state.noticeMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeNotice()
        }
    }

    // Load older messages when the user scrolls near the oldest end of the
    // history. The list uses reverseLayout, so index 0 is the newest message at
    // the bottom and the oldest messages live at the highest indices -- the
    // trigger must therefore watch the *last* visible item, not the first.
    val shouldLoadOlder by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index
                ?: return@derivedStateOf false
            lastVisible >= info.totalItemsCount - 3 && state.hasMoreOlder && !state.isLoadingOlder
        }
    }
    LaunchedEffect(shouldLoadOlder) {
        if (shouldLoadOlder) viewModel.loadOlder()
    }

    // Jump to the newest message whenever a fresh one arrives while pinned near
    // the bottom (reverseLayout => index 0 is the newest).
    val atBottom by remember {
        derivedStateOf { listState.firstVisibleItemIndex <= 1 }
    }
    LaunchedEffect(state.messages.lastOrNull()?.localId) {
        if (atBottom) listState.animateScrollToItem(0)
    }

    // Counts messages that arrive while the user is scrolled away from the
    // newest one, so the jump-to-latest button can show how many are waiting.
    var pendingNewCount by remember { mutableStateOf(0) }
    LaunchedEffect(state.messages.lastOrNull()?.localId) {
        if (state.messages.isNotEmpty() && !atBottom) pendingNewCount += 1
    }
    LaunchedEffect(atBottom) {
        if (atBottom) pendingNewCount = 0
    }

    val openProfile = {
        val id = state.otherUserId
        if (id.isNotBlank()) onOpenProfile(id)
        else viewModel.showNotice("Couldn't open this profile yet.")
    }

    // ---- multi-select helpers ----
    val exitSelectionMode = {
        selectionMode = false
        selectedIds = emptySet()
    }
    val copySelected = {
        val text = state.messages
            .filter { it.localId in selectedIds && it.actionCapabilities(state.currentUserId).canCopy }
            .joinToString("\n") { it.text.orEmpty() }
        if (text.isNotBlank()) {
            clipboard.setText(AnnotatedString(text))
            scope.launch { snackbarHostState.showSnackbar("Copied") }
        }
        exitSelectionMode()
    }
    val forwardSelected = {
        // ForwardPicker supports one message. Never silently discard the rest
        // of a user's multi-selection.
        if (canForwardSelection(selectedIds.size)) {
            state.messages.firstOrNull { it.localId in selectedIds && it.actionCapabilities(state.currentUserId).canExport }?.let { forwardingMessage = it }
            exitSelectionMode()
        }
    }
    val deleteSelected = {
        state.messages.filter { it.localId in selectedIds }.forEach { viewModel.deleteForMe(it) }
        exitSelectionMode()
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val fontScale = maxOf(
            LocalDensity.current.fontScale,
            MaterialTheme.typography.titleMedium.fontSize.value / 16f,
        )
        // Voice and video are primary actions in a 1:1 chat, so they stay in the
        // header on every supported width instead of being demoted to the
        // overflow menu. The previous 420dp/500dp gates hid both buttons on the
        // 360–412dp phones that make up most of the install base, which made
        // calling effectively undiscoverable.
        //
        // Width is no longer the constraint. What can genuinely break the title
        // is an extreme accessibility font scale, where two 48dp call targets
        // plus Back, avatar and overflow leave almost nothing for the name. In
        // that case only the video button folds into the overflow menu; voice
        // calling stays visible because it is the more common action.
        val callActionsSupported = !state.isGroup && state.conversationId.isNotBlank()
        val voiceInHeader = callActionsSupported
        val videoInHeader = callActionsSupported && fontScale <= 1.60f
        GagaScaffold(
            title = if (selectionMode) "${selectedIds.size} selected" else state.title,
            compactHeader = true,
            subtitle = when {
                state.isOtherTyping -> "typing\u2026"
                // Groups/channels show the participant count; direct chats show
                // presence. This makes the header identity unambiguous (P1).
                state.isGroup && state.memberCount > 0 -> "${state.memberCount} members"
                else -> state.subtitle
            },
            onBack = onNavigateBack,
            avatarUrl = state.otherUserAvatar ?: state.avatarUrl,
            avatarStatus = state.otherUserStatus,
            // 38dp keeps the peer recognisable without eating title width.
            avatarSize = 38.dp,
            // Pin the chat toolbar to 56dp so the call actions never squeeze it.
            minHeaderHeight = 56.dp,
            onTitleClick = openProfile,
            snackbarHostState = snackbarHostState,
            actions = {
                if (selectionMode) {
                    var selectionMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { selectionMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Selected message actions")
                    }
                    DropdownMenu(expanded = selectionMenu, onDismissRequest = { selectionMenu = false }) {
                        DropdownMenuItem(text = { Text("Copy text") },
                            enabled = state.messages.any { it.localId in selectedIds && it.actionCapabilities(state.currentUserId).canCopy },
                            onClick = { selectionMenu = false; copySelected() })
                        DropdownMenuItem(text = { Text("Forward") }, enabled = canForwardSelection(selectedIds.size) && state.messages.any { it.localId in selectedIds && it.actionCapabilities(state.currentUserId).canExport },
                            onClick = { selectionMenu = false; forwardSelected() })
                        DropdownMenuItem(text = { Text("Delete for me") }, enabled = selectedIds.isNotEmpty(),
                            onClick = { selectionMenu = false; deleteSelected() })
                    }
                    IconButton(onClick = { exitSelectionMode() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                    }
                } else {
                    // Nearby relay is a direct-chat action only. It uses a short-
                    // lived QR secret and requires the two users to verify the
                    // same session fingerprint before messages can flow.
                    if (!state.isGroup && state.otherUserId.isNotBlank()) {
                        IconButton(
                            onClick = { showNearbyPairing = true },
                            modifier = Modifier.testTag("chat-header-nearby-relay"),
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Nearby secure chat")
                        }
                    }
                    // 1:1 LiveKit calling is supported. Do not display the same
                    // controls on group conversations without group-call support.
                    if (voiceInHeader) {
                        IconButton(
                            onClick = { onStartCall(state.conversationId, false) },
                            modifier = Modifier.testTag("chat-header-voice-call"),
                        ) {
                            Icon(Icons.Filled.Call, contentDescription = "Start voice call")
                        }
                    }
                    if (videoInHeader) {
                        IconButton(
                            onClick = { onStartCall(state.conversationId, true) },
                            modifier = Modifier.testTag("chat-header-video-call"),
                        ) {
                            Icon(Icons.Filled.Videocam, contentDescription = "Start video call")
                        }
                    }
                    ChatOverflowMenu(
                        // Only offered here when the header could not show it
                        // (extreme font scale), so the action is never lost.
                        onVoiceCall = if (!voiceInHeader && callActionsSupported) ({ onStartCall(state.conversationId, false) }) else null,
                        onVideoCall = if (!videoInHeader && callActionsSupported) ({ onStartCall(state.conversationId, true) }) else null,
                        onSearch = viewModel::toggleSearch,
                        onToggleMute = viewModel::toggleMute,
                        onChatBackground = { showBackgroundPicker = true },
                        onOpenMedia = { onOpenChatInfo(state.conversationId) },
                        onChatInfo = { onOpenChatInfo(state.conversationId) },
                        isMuted = state.isMuted,
                    )
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                // The app shell already owns the global offline banner. A
                // second banner inside chat added a full extra inset below
                // the title and shrank the message viewport.
                if (state.isSearching) {
                    MessageSearchBar(
                        query = state.searchQuery,
                        onQueryChange = viewModel::onSearchQueryChange,
                        onClose = viewModel::toggleSearch,
                    )
                }
                // Follow the actual GaGa theme, which may be manually set to
                // light/dark independently of Android's system appearance.
                val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val backgroundArgb = state.chatBackground.let { if (darkTheme) it.darkArgb else it.argb }
                MessengerChatBackdrop(
                    dark = darkTheme,
                    overrideColor = backgroundArgb?.let { Color(it) },
                    modifier = Modifier.weight(1f),
                ) {
                    val visible = state.visibleMessages
                    val isFiltering = state.isSearching && state.searchQuery.isNotBlank()
                    if (visible.isEmpty() && !state.isLoadingOlder) {
                        GagaEmptyState(
                            icon = Icons.AutoMirrored.Outlined.Chat,
                            title = if (isFiltering) "No matches" else "No messages yet",
                            description = when {
                                isFiltering -> "Try a different search term."
                                !state.isOnline -> "You're offline. Messages you send now will deliver when you reconnect."
                                else -> "Say hi to start the conversation."
                            },
                        )
                    } else {
                        MessageList(
                            messages = visible,
                            currentUserId = state.currentUserId,
                            myLastReadMessageId = state.myLastReadMessageId,
                            isLoadingOlder = state.isLoadingOlder,
                            isOtherTyping = state.isOtherTyping && !isFiltering,
                            typingAvatarUrl = state.otherUserAvatar ?: state.avatarUrl,
                            typingName = state.otherUserName.ifBlank { state.title },
                            members = state.members,
                            peerAvatarUrl = state.otherUserAvatar,
                            peerName = state.otherUserName,
                            isGroup = state.isGroup,
                            listState = listState,
                            selectionMode = selectionMode,
                            selectedIds = selectedIds,
                            onToggleSelect = { msg ->
                                selectedIds = if (msg.localId in selectedIds) {
                                    selectedIds - msg.localId
                                } else {
                                    selectedIds + msg.localId
                                }
                            },
                            onRetry = viewModel::retry,
                            onLongPress = { messageActionAnchor = null; viewModel.selectMessage(it) },
                            onLongPressAt = { message, bounds -> messageActionAnchor = bounds; viewModel.selectMessage(message) },
                            onMediaClick = { msg ->
                                viewerInitiallyMuted = false
                                // F12: documents open in an external viewer; only
                                // photos/videos use the in-app full-screen viewer.
                                if (msg.isViewOnce) {
                                    viewOnceMessage = msg
                                } else if (msg.type == MessageType.FILE) {
                                    documentOpener.open(msg)
                                } else {
                                    viewerMessage = msg
                                }
                            },
                            onReactionClick = { m, e -> viewModel.toggleReaction(m, e) },
                            onVotePoll = { m, i -> viewModel.votePoll(m, i) },
                            onStopLiveLocation = { m -> viewModel.stopLiveLocation(m) },
                            onCallBack = { isVideo ->
                                onStartCall(state.conversationId, isVideo)
                            },
                            linkPreviews = linkPreviews,
                            onRequestLinkPreview = viewModel::requestLinkPreview,
                            onOpenContact = { selectedContactCard = it; viewModel.prepareSharedContact(it) },
                            onReplyClick = { target ->
                                val idx = visible.indexOfFirst {
                                    it.localId == target.localId
                                }
                                if (idx >= 0) {
                                    // Flash the quoted bubble so the user can see
                                    // *which* message they jumped to, not just
                                    // that the list moved.
                                    highlightedLocalId = target.localId
                                    scope.launch {
                                        // reverseLayout: scroll index = size - 1 - idx
                                        val target0 = visible.size - 1 - idx
                                        listState.animateScrollToItem(target0)
                                        delay(JUMP_HIGHLIGHT_MS)
                                        if (highlightedLocalId == target.localId) highlightedLocalId = null
                                    }
                                }
                            },
                            highlightedLocalId = highlightedLocalId,
                            savedMessageIds = state.savedMessageIds,
                            transcripts = state.transcripts,
                            transcribingIds = state.transcribingMessageIds,
                            transcriptErrors = state.transcriptErrors,
                            onRequestTranscript = { message ->
                                message.serverMessageId?.let(viewModel::transcribeVoiceMessage)
                            },
                        )
                    }

                    // Scroll-to-bottom affordance (Phase 12.2): appears the moment
                    // the user scrolls away from the newest message.
                    ScrollToBottomButton(
                        visible = !atBottom,
                        count = pendingNewCount,
                        onClick = { scope.launch { listState.animateScrollToItem(0) } },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(GagaDimens.space16),
                    )
                }
                // A suggestion never writes a task/event itself. Both options open the
                // existing record editor, where the user must explicitly save.
                val latestPlanMessage = state.messages.lastOrNull()?.takeIf {
                    it.localId != dismissedPlanMessageId && looksLikeAPlan(it.text.orEmpty())
                }
                if (latestPlanMessage != null && !selectionMode && !state.isSearching) {
                    ChatPlanSuggestion(
                        onCreateEvent = {
                            dismissedPlanMessageId = latestPlanMessage.localId
                            onDailyAction("event", latestPlanMessage.text.orEmpty(),
                                latestPlanMessage.conversationId, latestPlanMessage.serverMessageId.orEmpty())
                        },
                        onRemind = {
                            dismissedPlanMessageId = latestPlanMessage.localId
                            onDailyAction("reminder", latestPlanMessage.text.orEmpty(),
                                latestPlanMessage.conversationId, latestPlanMessage.serverMessageId.orEmpty())
                        },
                        onDismiss = { dismissedPlanMessageId = latestPlanMessage.localId },
                    )
                }
                // A queued message used to look identical whether the phone was
                // online or had been offline for hours: a small cloud icon on the
                // bubble and nothing else. Say it plainly, above the composer,
                // where the user is looking after tapping send.
                if (state.hasQueued && !selectionMode) {
                    QueuedSendBanner(
                        queued = state.messages.count { it.status == MessageStatus.PENDING },
                        online = state.isOnline,
                    )
                }
                when (val nearby = state.nearbySession) {
                    is NearbyTransportSessionState.Connecting -> NearbySessionBanner(
                        text = "Connecting to ${nearby.peerUserId.take(8)}…",
                        onDisconnect = viewModel::disconnectNearbyPeer,
                    )
                    is NearbyTransportSessionState.AwaitingConfirmation -> NearbySessionBanner(
                        text = "Compare this code on both phones: ${nearby.sessionFingerprint}",
                        onDisconnect = viewModel::disconnectNearbyPeer,
                        onConfirm = viewModel::confirmNearbyPeerIdentity,
                    )
                    is NearbyTransportSessionState.Connected -> NearbySessionBanner(
                        text = "Nearby relay connected · ${nearby.transport.replace('_', ' ').lowercase()}",
                        onDisconnect = viewModel::disconnectNearbyPeer,
                    )
                    is NearbyTransportSessionState.Failed -> NearbySessionBanner(
                        text = "Nearby relay stopped · ${nearby.reason}",
                        onDisconnect = viewModel::disconnectNearbyPeer,
                    )
                    NearbyTransportSessionState.Disconnected -> Unit
                }
                MessageComposer(
                    draft = state.draft,
                    onDraftChange = viewModel::onDraftChange,
                    onSend = viewModel::send,
                    replyTo = state.replyTo,
                    onCancelReply = { viewModel.setReplyTo(null) },
                    editingMessage = state.editingMessage,
                    onCancelEdit = viewModel::cancelEdit,
                    onAttach = { showFileBrowser = true },
                    onPickImage = mediaPicker.pickImages,
                    onTakePhoto = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) mediaPicker.takePhoto()
                        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onPickVideo = mediaPicker.pickVideo,
                    onPickAudio = mediaPicker.pickAudio,
                    onShareLocation = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) viewModel.shareLocation() else locationPermissionLauncher.launch(arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ))
                    },
                    onPickContact = { showGaGaContacts = true },
                    onShareLiveLocation = {
                        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) showLiveLocationPicker = true else liveLocationPermissionLauncher.launch(arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                        ))
                    },
                    onSendPoll = {
                        pollSeedQuestion = ""
                        showPollComposer = true
                    },
                    onScheduleClick = { showSchedulePicker = true },
                    onTransferCoins = onTransferCoins,
                    onSplitBill = { showSplitBillFromMenu = true },
                    onOpenPaymentHistory = onOpenPaymentHistory,
                    onTranslateDraft = {
                        if (state.draft.isBlank()) scope.launch { snackbarHostState.showSnackbar("Write a message first, then translate it.") }
                        else translateDraftOpen = true
                    },
                    onOpenStickers = {
                        viewModel.loadStickers()
                        showStickerTray = true
                    },
                    isRecording = state.isRecording,
                    recordingElapsedMs = state.recordingElapsedMs,
                    recordingLevels = state.recordingLevels,
                    onStartRecording = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            viewModel.startVoiceRecording()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onStopRecording = viewModel::stopVoiceRecordingAndSend,
                    onCancelRecording = viewModel::cancelVoiceRecording,
                    enterToSend = enterToSend,
                    mentionCandidates = state.mentionCandidates,
                    canPost = state.canPost,
                )
            }
        }

        viewOnceMessage?.let { message -> ViewOncePhotoDialog(message, onDismiss = { viewOnceMessage = null }) }
        viewerMessage?.let { message ->
            MediaViewerOverlay(initiallyMuted = viewerInitiallyMuted,message = message, onDismiss = { viewerMessage = null },
                onForward = { source -> viewerMessage = null; forwardingMessage = source },
                onFavorite = { source -> viewerMessage = null; viewModel.saveMessage(source) },
                onEditCopy = { uri -> viewerMessage = null; reviewUris = listOf(uri) },
                onLocate = {
                    viewerMessage = null
                    // Message rows occupy one lazy item each; typing adds a prefix.
                    val index = state.visibleMessages.asReversed().indexOfFirst { it.localId == message.localId }
                    if (index >= 0) scope.launch { listState.animateScrollToItem(index + if (state.isOtherTyping && !state.isSearching) 1 else 0) }
                },
                onAllMedia = { viewerMessage = null; onOpenChatInfo(state.conversationId) })
        }

        if (showFileBrowser) AttachmentBrowserSheet(
            messages = state.messages,
            onDismiss = { showFileBrowser = false },
            onPhoneFile = { showFileBrowser = false; mediaPicker.pickFile() },
            onGallery = { showFileBrowser = false; mediaPicker.pickImages() },
            onSend = { source -> showFileBrowser = false; viewModel.forwardMessage(source) },
            onScanDocument = { showFileBrowser = false; launchDocumentScanner() })
        if (showGaGaContacts) GaGaContactPickerSheet(
            onDismiss = { showGaGaContacts = false },
            onPhoneContact = { showGaGaContacts = false; contactPicker() },
            onPick = { card -> showGaGaContacts = false; pendingContactCard = card })
        pendingFileReview?.let { (uri, kind) -> FileReviewDialog(uri, kind, state.title,
            onDismiss = { pendingFileReview = null },
            onSend = { pendingFileReview = null; viewModel.sendMedia(uri, kind) }) }
        scannedDocument?.let { scan ->
            DocumentScanReviewDialog(
                pdfUri = scan.pdfUri,
                pageCount = scan.pageCount,
                pageImages = scan.pageImages,
                onDismiss = { scannedDocument = null },
                onSendOriginal = { uri -> scannedDocument = null; pendingFileReview = uri to "file" },
                onSendTranslated = { uri -> scannedDocument = null; pendingFileReview = uri to "file" },
            )
        }
        LaunchedEffect(state.currentUserId) {
            reviewUris = null; videoReviewUri = null; pendingFileReview = null; pendingContactCard = null; selectedContactCard = null
            viewerMessage = null; forwardingMessage = null; showFileBrowser = false; showGaGaContacts = false
            viewOnceMessage = null
        }

        DocumentOpenOverlay(state = documentOpener.state, onDismiss = documentOpener::dismiss)

        DocumentSaveOverlay(state = documentSaver.state, onDismiss = documentSaver::dismiss)

        pendingLocation?.let { preview ->
            LocationPreviewDialog(
                preview = preview,
                savedPlaces = savedPlaces,
                isRefreshingLocation = isRefreshingLocation,
                onRefreshLocation = viewModel::refreshLocationPreview,
                onConfirm = { lat, lon -> viewModel.confirmShareLocation(lat, lon) },
                onSaveFavourite = { label, detail, lat, lon ->
                    viewModel.saveLocationFavourite(label, detail, lat, lon)
                },
                onDeleteFavourite = viewModel::deleteLocationFavourite,
                onStartLiveLocation = {
                    viewModel.dismissLocationPreview()
                    showLiveLocationPicker = true
                },
                onDismiss = viewModel::dismissLocationPreview,
            )
        }

        reviewUris?.let { uris ->
            MediaReviewSheet(
                uris = uris,
                recipientName = state.title,
                onSendViewOnce = if (state.isGroup) null else { uri -> viewModel.sendViewOnce(uri); reviewUris = null },
                onDismiss = { reviewUris = null },
                onSend = { ordered, caption, original ->
                    viewModel.sendImageAlbum(ordered, caption, original)
                    reviewUris = null
                },
            )
        }

        selectedContactCard?.let { card ->
            app.gagachat.feature.chat.presentation.components.SharedContactSheet(
                message = card, currentUserId = state.currentUserId, action = sharedContactAction,
                onDismiss = { selectedContactCard = null },
                onAdd = { viewModel.addSharedContact(card) },
                onProfile = { id -> selectedContactCard = null; onOpenProfile(id) },
            )
        }
        pendingContactCard?.let { card ->
            ContactCardConfirmDialog(
                contact = card,
                onDismiss = { pendingContactCard = null },
                onConfirm = { name, phone ->
                    viewModel.shareContact(name, phone, card.userId, card.avatar)
                    pendingContactCard = null
                },
            )
        }

        videoReviewUri?.let { uri ->
            VideoReviewSheet(
                uri = uri,
                onDismiss = { videoReviewUri = null },
                onSend = { editedUri, caption ->
                    viewModel.sendMedia(editedUri, "video", caption)
                    videoReviewUri = null
                },
            )
        }

        forwardingMessage?.let { message ->
            ForwardPickerSheet(
                message = message,
                onDismiss = { forwardingMessage = null },
                onForwarded = { count ->
                    forwardingMessage = null
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            when {
                                count <= 0 -> "Couldn't forward. Please retry."
                                count == 1 -> "Forwarded to 1 chat"
                                else -> "Forwarded to $count chats"
                            },
                        )
                    }
                },
            )
        }

        state.selectedMessage?.let { selected ->
            MessageActionSheet(
                anchor = messageActionAnchor,
                onSilentPlay = { viewerInitiallyMuted = true; viewerMessage = selected; viewModel.selectMessage(null) },
                onOpen = {
                    viewerInitiallyMuted = false
                    viewModel.selectMessage(null)
                    if (selected.type == MessageType.FILE) documentOpener.open(selected)
                    else if (selected.type == MessageType.LOCATION) openMessageLocation(context, selected)
                    else viewerMessage = selected
                },
                message = selected,
                isPinned = state.pinnedMessages.any { it.messageId == selected.serverMessageId },
                onPin = { viewModel.pinMessage(selected) },
                onUnpin = { viewModel.unpinMessage(selected) },
                currentUserId = state.currentUserId,
                isGroup = state.isGroup,
                onDismiss = { viewModel.selectMessage(null) },
                onReply = {
                    viewModel.setReplyTo(selected)
                    viewModel.selectMessage(null)
                },
                onReact = { emoji ->
                    viewModel.toggleReaction(selected, emoji)
                    viewModel.selectMessage(null)
                },
                onEdit = {
                    viewModel.startEdit(selected)
                    viewModel.selectMessage(null)
                },
                onForward = {
                    // F14: open a recipient picker instead of re-sending into the
                    // current conversation.
                    forwardingMessage = selected
                    viewModel.selectMessage(null)
                },
                onCopy = {
                    clipboard.setText(AnnotatedString(selected.text.orEmpty()))
                    viewModel.selectMessage(null)
                    scope.launch { snackbarHostState.showSnackbar("Copied") }
                },
                onDelete = {
                    viewModel.deleteMessage(selected)
                    viewModel.selectMessage(null)
                },
                onDeleteForMe = {
                    viewModel.deleteForMe(selected)
                    viewModel.selectMessage(null)
                },
                onSave = { viewModel.toggleStar(selected); viewModel.selectMessage(null) },
                onSaveToDevice = {
                    viewModel.selectMessage(null)
                    documentSaver.save(selected)
                },
                onTask = { viewModel.selectMessage(null); onDailyAction("task", selected.text.orEmpty(), selected.conversationId, selected.serverMessageId.orEmpty()) },
                onNote = { viewModel.selectMessage(null); onDailyAction("note", selected.text.orEmpty(), selected.conversationId, selected.serverMessageId.orEmpty()) },
                onRemind = { viewModel.selectMessage(null); onDailyAction("reminder", selected.text.orEmpty(), selected.conversationId, selected.serverMessageId.orEmpty()) },
                onExpense = { viewModel.selectMessage(null); onDailyAction("expense", selected.text.orEmpty(), selected.conversationId, selected.serverMessageId.orEmpty()) },
                onSplitBill = {
                    splitSourceMessage = selected
                    viewModel.selectMessage(null)
                },
                onTranslate = {
                    translateSourceMessage = selected
                    viewModel.selectMessage(null)
                },
                onOpenLocation = {
                    openMessageLocation(context, selected)
                    viewModel.selectMessage(null)
                },
                onShareLocation = {
                    shareMessageLocation(context, selected)
                    viewModel.selectMessage(null)
                },
                onStartLiveLocation = {
                    viewModel.selectMessage(null)
                    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (fine || coarse) showLiveLocationPicker = true else liveLocationPermissionLauncher.launch(arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ))
                },
                onSaveLocationPlan = {
                    viewModel.selectMessage(null)
                    onDailyAction("note", locationPlanText(selected), selected.conversationId, selected.serverMessageId.orEmpty())
                },
                onEvent = { viewModel.selectMessage(null); onDailyAction("event", selected.text.orEmpty(), selected.conversationId, selected.serverMessageId.orEmpty()) },
                onPoll = {
                    pollSeedQuestion = selected.text.orEmpty()
                    viewModel.selectMessage(null)
                    showPollComposer = true
                },
                onMessageInfo = {
                    infoMessage = selected
                    viewModel.selectMessage(null)
                },
                onSelectMultiple = {
                    selectionMode = true
                    selectedIds = setOf(selected.localId)
                    viewModel.selectMessage(null)
                },
                isStarred = selected.serverMessageId?.let { it in state.savedMessageIds } == true,
            )
        }

        infoMessage?.let { info ->
            MessageInfoDialog(
                message = info,
                currentUserId = state.currentUserId,
                onDismiss = { infoMessage = null },
            )
        }

        if (splitSourceMessage != null || showSplitBillFromMenu) {
            val source = splitSourceMessage
            SplitBillDialog(
                members = state.members,
                currentUserId = state.currentUserId,
                suggestedAmount = source?.let { SmartActionDetector.money(it.text)?.amountText },
                suggestedCurrency = source?.let { SmartActionDetector.money(it.text)?.currency },
                onDismiss = {
                    splitSourceMessage = null
                    showSplitBillFromMenu = false
                },
                onCreate = { title, amountMinor, currency, participantIds ->
                    viewModel.createSplitBill(
                        title = title,
                        totalMinor = amountMinor,
                        currency = currency,
                        participantIds = participantIds,
                        sourceMessageId = source?.serverMessageId,
                    )
                    splitSourceMessage = null
                    showSplitBillFromMenu = false
                },
            )
        }

        if (translateDraftOpen && state.draft.isNotBlank()) {
            TranslateDialog(
                originalText = state.draft,
                onDismiss = { translateDraftOpen = false },
                onTranslationReady = { translated ->
                    viewModel.onDraftChange(translated)
                    translateDraftOpen = false
                },
                translationActionLabel = "Use translated text",
            )
        }
        translateSourceMessage?.let { source ->
            TranslateDialog(
                originalText = source.text.orEmpty(),
                onDismiss = { translateSourceMessage = null },
            )
        }

        if (showPollComposer) {
            PollComposerDialog(
                initialQuestion = pollSeedQuestion,
                onDismiss = {
                    showPollComposer = false
                    pollSeedQuestion = ""
                },
                onSend = { question, options ->
                    viewModel.sendPoll(question, options)
                    showPollComposer = false
                    pollSeedQuestion = ""
                },
            )
        }

        if (showLiveLocationPicker) {
            LiveLocationDurationDialog(
                onDismiss = { showLiveLocationPicker = false },
                onSelect = { duration ->
                    viewModel.shareLiveLocation(duration)
                    showLiveLocationPicker = false
                },
            )
        }

        if (showSchedulePicker) {
            ScheduleMessageDialog(
                onDismiss = { showSchedulePicker = false },
                onSchedule = { scheduledAt ->
                    viewModel.scheduleSend(scheduledAt)
                    showSchedulePicker = false
                },
            )
        }

        if (showStickerTray) {
            val stickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showStickerTray = false },
                sheetState = stickerSheetState,
            ) {
                Text(
                    text = "Stickers",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space4),
                )
                StickerTray(
                    packs = stickerPacks,
                    recentAssetPaths = recentStickers,
                    onPick = { sticker ->
                        viewModel.sendSticker(sticker)
                        showStickerTray = false
                    },
                )
                androidx.compose.foundation.layout.Spacer(
                    Modifier.padding(bottom = GagaDimens.space16),
                )
            }
        }

        if (showNearbyPairing) {
            NearbyPairingDialog(
                conversationTitle = state.otherUserName.ifBlank { state.title },
                pairingQr = nearbyPairingQr,
                peers = nearbyPeers,
                session = state.nearbySession,
                onCreatePairing = { viewModel.createNearbyPairingQr(it) },
                onScanPairing = { viewModel.consumeNearbyPairingQr(it) },
                onConnect = { viewModel.connectNearbyPeer(it) },
                onConfirmIdentity = { viewModel.confirmNearbyPeerIdentity() },
                onDisconnect = { viewModel.disconnectNearbyPeer() },
                onStopDiscovery = { viewModel.stopNearbyDiscovery() },
                onDismiss = { showNearbyPairing = false },
            )
        }

        if (showBackgroundPicker) {
            ChatBackgroundPicker(
                selected = state.chatBackground,
                isCustom = state.hasCustomChatBackground,
                onSelect = {
                    // Keep the picker open so the user can preview several
                    // palettes before choosing one or applying it globally.
                    viewModel.selectChatBackground(it)
                },
                onUseGlobal = {
                    viewModel.useGlobalChatBackground()
                    showBackgroundPicker = false
                },
                onSetGlobal = {
                    viewModel.selectGlobalChatBackground(it)
                    viewModel.useGlobalChatBackground()
                    showBackgroundPicker = false
                },
                onDismiss = { showBackgroundPicker = false },
            )
        }
    }
}

@Composable
private fun NearbyPairingDialog(
    conversationTitle: String,
    pairingQr: NearbyPairingQr?,
    peers: List<NearbyPeerDevice>,
    session: NearbyTransportSessionState,
    onCreatePairing: (NearbyTransportKind) -> Unit,
    onScanPairing: (String) -> Unit,
    onConnect: (String) -> Unit,
    onConfirmIdentity: () -> Unit,
    onDisconnect: () -> Unit,
    onStopDiscovery: () -> Unit,
    onDismiss: () -> Unit,
) {
    app.gagachat.core.ui.security.SensitiveScreenEffect()
    val context = LocalContext.current
    var transport by remember { mutableStateOf(NearbyTransportKind.BLUETOOTH) }
    var scanning by remember { mutableStateOf(false) }
    var pastedQr by remember { mutableStateOf("") }
    var permissionError by remember { mutableStateOf<String?>(null) }
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val granted = result.values.all { it }
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (granted) action?.invoke() else permissionError = "Nearby permission was not granted. You can enable it in Android Settings."
    }
    val discoverableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != android.app.Activity.RESULT_OK) {
            permissionError = "Bluetooth discoverability was not enabled. The other phone may not find this device."
        }
    }

    fun permissionsFor(kind: NearbyTransportKind, host: Boolean): Array<String> = when (kind) {
        NearbyTransportKind.BLUETOOTH -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (host) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
            else arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else if (host) emptyArray() else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        NearbyTransportKind.WIFI_DIRECT -> if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun runWithPermissions(kind: NearbyTransportKind, host: Boolean, action: () -> Unit) {
        val missing = permissionsFor(kind, host).filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        permissionError = null
        if (missing.isEmpty()) action() else {
            pendingPermissionAction = action
            permissionLauncher.launch(missing)
        }
    }

    fun createHostQr() {
        runWithPermissions(transport, host = true) {
            onCreatePairing(transport)
            if (transport == NearbyTransportKind.BLUETOOTH && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                discoverableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                })
            } else if (transport == NearbyTransportKind.BLUETOOTH) {
                discoverableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                    putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                })
            }
        }
    }

    fun startGuestScan(raw: String) {
        if (raw.isBlank()) {
            permissionError = "Scan a GaGa nearby QR code or paste its content first."
            return
        }
        runWithPermissions(transport, host = false) {
            onScanPairing(raw.trim())
            scanning = false
            pastedQr = ""
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nearby secure chat") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Pair with ${conversationTitle}. Messages use an encrypted local connection when internet access is unavailable.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { transport = NearbyTransportKind.BLUETOOTH; permissionError = null }) {
                        Text(if (transport == NearbyTransportKind.BLUETOOTH) "✓ Bluetooth" else "Bluetooth")
                    }
                    OutlinedButton(onClick = { transport = NearbyTransportKind.WIFI_DIRECT; permissionError = null }) {
                        Text(if (transport == NearbyTransportKind.WIFI_DIRECT) "✓ Wi-Fi Direct" else "Wi-Fi Direct")
                    }
                }
                if (pairingQr != null) {
                    Text("Show this ${pairingQr.transport.name.replace('_', ' ').lowercase()} QR to ${conversationTitle}", style = MaterialTheme.typography.titleSmall)
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        GagaQrCode(
                            content = pairingQr.value,
                            size = 220.dp,
                            contentDescription = "Temporary nearby pairing QR code",
                        )
                    }
                    Text("This code expires automatically. Keep both phones nearby and make sure Bluetooth discoverability is enabled if you chose Bluetooth.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Button(onClick = ::createHostQr, modifier = Modifier.fillMaxWidth()) {
                        Text("Create my pairing QR")
                    }
                    OutlinedButton(onClick = { scanning = !scanning }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (scanning) "Hide QR scanner" else "Scan the other phone's QR")
                    }
                    if (scanning) {
                        QrCameraScanner(
                            requestPermissionOnOpen = true,
                            onCodeScanned = ::startGuestScan,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = pastedQr,
                            onValueChange = { pastedQr = it.take(4096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Or paste pairing QR content") },
                            minLines = 2,
                        )
                        OutlinedButton(onClick = { startGuestScan(pastedQr) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Verify QR and find devices")
                        }
                    }
                    if (peers.isNotEmpty()) {
                        Text("Nearby devices", style = MaterialTheme.typography.titleSmall)
                        peers.forEach { peer ->
                            OutlinedButton(
                                onClick = { onConnect(peer.id) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Connect · ${peer.name}")
                            }
                        }
                    }
                }
                when (session) {
                    is NearbyTransportSessionState.AwaitingConfirmation -> {
                        Text("Compare this fingerprint on both phones before accepting:", style = MaterialTheme.typography.bodyMedium)
                        Text(session.sessionFingerprint, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Button(onClick = onConfirmIdentity, modifier = Modifier.fillMaxWidth()) {
                            Text("I verified the fingerprint")
                        }
                    }
                    is NearbyTransportSessionState.Connected -> Text(
                        "Secure nearby connection active (${session.transport.replace('_', ' ').lowercase()}).",
                        color = MaterialTheme.colorScheme.primary,
                    )
                    is NearbyTransportSessionState.Connecting -> Text("Connecting securely…")
                    is NearbyTransportSessionState.Failed -> Text(session.reason, color = MaterialTheme.colorScheme.error)
                    NearbyTransportSessionState.Disconnected -> Unit
                }
                permissionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            TextButton(onClick = { onStopDiscovery(); onDisconnect(); onDismiss() }) { Text("Cancel pairing") }
        },
    )
}

/** A chat-scoped wallpaper picker; an explicit action changes the global default. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatBackgroundPicker(
    selected: ChatBackground,
    isCustom: Boolean,
    onSelect: (ChatBackground) -> Unit,
    onUseGlobal: () -> Unit,
    onSetGlobal: (ChatBackground) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GagaDimens.space20)
                .padding(bottom = GagaDimens.space24),
        ) {
            Text(
                text = "Chat Background",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = GagaDimens.space4),
            )
            Text(
                text = "Pick a color for this chat. Other chats will not change.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = GagaDimens.space16),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .clickable(onClick = onUseGlobal)
                        .padding(vertical = GagaDimens.space12, horizontal = GagaDimens.space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Use global chat background",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isCustom) Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                HorizontalDivider()
                ChatBackground.entries.forEach { option ->
                    val argb = if (darkTheme) option.darkArgb else option.argb
                    val swatch = argb?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceVariant
                    val isSelected = isCustom && option == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onSelect(option) }
                            .padding(vertical = GagaDimens.space8, horizontal = GagaDimens.space4),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(GagaDimens.space12),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(swatch),
                        )
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                HorizontalDivider()
                Text(
                    text = "To change the wallpaper for every chat:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = GagaDimens.space12),
                )
                TextButton(
                    onClick = { onSetGlobal(selected) },
                    enabled = isCustom,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Use this color for all chats") }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Done")
                }
            }
        }
    }
}

/**
 * Floating "jump to latest" button shown when the user scrolls up the history.
 * A badge shows how many new messages have arrived while scrolled away, so the
 * user knows what is waiting before tapping.
 */
@Composable
private fun ScrollToBottomButton(
    visible: Boolean,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            SmallFloatingActionButton(
                onClick = onClick,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Icon(Icons.Outlined.ArrowDownward, contentDescription = "Jump to latest")
            }
            if (count > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = 6.dp, y = (-6).dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (count > 99) "99+" else count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

/**
 * Long-press message action sheet (Phase 4.5): quick reactions plus reply, edit,
 * forward, copy and delete. Edit/delete are only offered for the user's own
 * messages; copy only for text.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MessageActionSheet(
    anchor: Rect?,
    onSilentPlay: () -> Unit,
    onOpen: () -> Unit,
    message: Message,
    isPinned: Boolean,
    onPin: () -> Unit,
    onUnpin: () -> Unit,
    currentUserId: String,
    isGroup: Boolean,
    onDismiss: () -> Unit,
    onReply: () -> Unit,
    onReact: (String) -> Unit,
    onEdit: () -> Unit,
    onForward: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onDeleteForMe: () -> Unit,
    onSave: () -> Unit,
    onSaveToDevice: () -> Unit,
    onTask: () -> Unit,
    onNote: () -> Unit,
    onRemind: () -> Unit,
    onExpense: () -> Unit,
    onSplitBill: () -> Unit,
    onTranslate: () -> Unit,
    onOpenLocation: () -> Unit,
    onShareLocation: () -> Unit,
    onStartLiveLocation: () -> Unit,
    onSaveLocationPlan: () -> Unit,
    onEvent: () -> Unit,
    onPoll: () -> Unit,
    onMessageInfo: () -> Unit,
    onSelectMultiple: () -> Unit,
    isStarred: Boolean,
) {
    val capabilities = message.actionCapabilities(currentUserId)
    val canEdit = capabilities.canEdit
    val canCopy = capabilities.canCopy
    val canDelete = capabilities.canDeleteForEveryone
    val canTranslate = capabilities.canTranslate
    val canStar = capabilities.canStar
    var showAdvancedActions by remember(message.localId) { mutableStateOf(false) }
    val smartSuggestions = remember(message.text, isGroup) {
        SmartActionDetector.detect(message.text, isGroup)
    }
    val hasLocationAction = (message.type == MessageType.LOCATION && message.latitude != null && message.longitude != null) || SmartActionDetector.hasLocation(message.text)

    var deleteOptions by remember { mutableStateOf(false) }
    MessageActionsPopup(anchor = anchor, onDismiss = onDismiss) {
        Column {
            val actions = buildList {
                if (!message.isDeleted) {
                    if (message.type == MessageType.VIDEO && !message.isViewOnce) add(MessageMenuAction("Silent play", Icons.AutoMirrored.Filled.VolumeOff, onSilentPlay))
                    if (!message.isViewOnce) add(MessageMenuAction("Forward", Icons.AutoMirrored.Outlined.Forward, onForward))
                    if (canStar) add(
                        MessageMenuAction(
                            label = if (isStarred) "Unstar" else "Star",
                            icon = if (isStarred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            onClick = onSave,
                        )
                    )
                    if (canTranslate) add(MessageMenuAction("Translate", Icons.Outlined.Language, onTranslate))
                    add(MessageMenuAction("Delete", Icons.Filled.Delete) { deleteOptions = true })
                    add(MessageMenuAction("Select", Icons.Outlined.Checklist, onSelectMultiple))
                    add(MessageMenuAction("Quote", Icons.AutoMirrored.Outlined.Reply, onReply))
                    if (!message.isViewOnce) add(MessageMenuAction("Reminder", Icons.Outlined.NotificationsActive, onRemind))
                    if (canCopy) add(MessageMenuAction("Copy", Icons.Outlined.ContentCopy, onCopy))
                    if (!message.isViewOnce && message.type in setOf(MessageType.IMAGE, MessageType.VIDEO, MessageType.FILE, MessageType.LOCATION))
                        add(MessageMenuAction("Open", Icons.Outlined.OpenInNew, onOpen))
                    add(MessageMenuAction(if (showAdvancedActions) "Less" else "More", Icons.Filled.MoreHoriz) { showAdvancedActions = !showAdvancedActions })
                } else add(MessageMenuAction("Delete for me", Icons.Filled.Delete, onDeleteForMe))
            }
            MessageActionGrid(actions)
            if (!message.isDeleted && showAdvancedActions) {
                HorizontalDivider()
                androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, maxItemsInEachRow = 6) {
                    QuickReactions.forEach { emoji ->
                        TextButton(onClick = { onReact(emoji) }, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
                    }
                }
                if (canEdit) ActionRow(Icons.Outlined.Edit, "Edit", onEdit)
                if (isPinned) ActionRow(Icons.Filled.Bookmark, "Unpin for everyone", onUnpin)
                else if (!message.isDeleted && !message.isViewOnce && message.serverMessageId != null) ActionRow(Icons.Filled.Bookmark, "Pin for everyone", onPin)
                if (message.type == MessageType.FILE && !message.isViewOnce) ActionRow(Icons.Outlined.Download, "Save to device", onSaveToDevice)
                HorizontalDivider(modifier = Modifier.padding(vertical = GagaDimens.space4))
                if (capabilities.canExport) {
                if (smartSuggestions.isNotEmpty()) {
                    Text("Suggested", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = GagaDimens.space24, vertical = GagaDimens.space8))
                    smartSuggestions.forEach { suggestion ->
                        when (suggestion.kind) {
                            SmartActionKind.EVENT -> ActionRow(Icons.Outlined.CalendarMonth, suggestion.label, onEvent)
                            SmartActionKind.REMINDER -> ActionRow(Icons.Outlined.NotificationsActive, suggestion.label, onRemind)
                            SmartActionKind.EXPENSE -> ActionRow(Icons.AutoMirrored.Outlined.ReceiptLong, suggestion.label, onExpense)
                            SmartActionKind.SPLIT_BILL -> ActionRow(Icons.Outlined.Group, suggestion.label, onSplitBill)
                            SmartActionKind.LOCATION -> ActionRow(Icons.Outlined.LocationOn, suggestion.label, onOpenLocation)
                            SmartActionKind.TASK -> ActionRow(Icons.Filled.TaskAlt, suggestion.label, onTask)
                            SmartActionKind.POLL -> ActionRow(Icons.Outlined.Poll, suggestion.label, onPoll)
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = GagaDimens.space4))
                }
                Text("GaGa Actions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = GagaDimens.space24, vertical = GagaDimens.space8))
                ActionRow(Icons.Outlined.CalendarMonth, "Create event", onEvent)
                ActionRow(Icons.Filled.TaskAlt, "Create task", onTask)
                ActionRow(Icons.Outlined.NotificationsActive, "Remind me", onRemind)
                ActionRow(Icons.AutoMirrored.Outlined.ReceiptLong, "Create expense", onExpense)
                ActionRow(Icons.Outlined.Group, "Split bill", onSplitBill)
                if (hasLocationAction) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = GagaDimens.space4))
                    Text("Location actions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = GagaDimens.space24, vertical = GagaDimens.space8))
                    ActionRow(Icons.Outlined.LocationOn, "Open map", onOpenLocation)
                    ActionRow(Icons.Outlined.ShareLocation, "Share this location", onShareLocation)
                    ActionRow(Icons.Outlined.LocationOn, "Start live location", onStartLiveLocation)
                    ActionRow(Icons.Filled.Bookmark, "Save location plan", onSaveLocationPlan)
                }
                if (!message.isViewOnce) ActionRow(Icons.AutoMirrored.Outlined.NoteAdd, "Save as private note", onNote)
                }
                ActionRow(Icons.Outlined.Info, "Message info", onMessageInfo)
            }
        }
    }
    if (deleteOptions) AlertDialog(
        onDismissRequest = { deleteOptions = false },
        title = { Text("Delete message?") },
        text = { Text("Delete for me removes it from your history. Delete for everyone removes your message for all participants.") },
        confirmButton = { Column {
            TextButton(onClick = { deleteOptions = false; onDeleteForMe() }) { Text("Delete for me") }
            if (canDelete) TextButton(onClick = { deleteOptions = false; onDelete() }) { Text("Delete for everyone", color = MaterialTheme.colorScheme.error) }
        } },
        dismissButton = { TextButton(onClick = { deleteOptions = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = GagaDimens.space24, vertical = GagaDimens.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.width(GagaDimens.space16))
        Text(text = label, color = tint, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Inline message search bar (reference screenshot 174606 — "Search Messages").
 * Filters the currently loaded history by text; the close button restores the
 * full conversation.
 */
@Composable
private fun MessageSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GagaDimens.space8, vertical = GagaDimens.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            app.gagachat.core.ui.component.GagaSearchBar(
                query = query, onQueryChange = onQueryChange,
                modifier = Modifier.weight(1f), placeholder = "Search messages",
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close search")
            }
        }
    }
}

@Composable
private fun NearbySessionBanner(
    text: String,
    onDisconnect: () -> Unit,
    onConfirm: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = text,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
        onConfirm?.let { confirm -> TextButton(onClick = confirm) { Text("Confirm") } }
        TextButton(onClick = onDisconnect) { Text("Disconnect") }
    }
}

/**
 * The conversation overflow menu, deliberately kept to everyday actions:
 * Search Messages, Mute/Unmute, Chat Background, Media/Links/Docs and Chat Info.
 * The risky moderation actions (Clear / Remove / Block / Report) now live inside
 * Chat Info's "Manage" section so they sit behind one extra, intentional tap
 * (P1). "View Profile" is reachable by tapping the header title, and "Send Money"
 * is offered from Chat Info's quick actions.
 */
@Composable
private fun ChatOverflowMenu(
    onSearch: () -> Unit,
    onToggleMute: () -> Unit,
    onChatBackground: () -> Unit,
    onOpenMedia: () -> Unit,
    onChatInfo: () -> Unit,
    isMuted: Boolean,
    onVoiceCall: (() -> Unit)? = null,
    onVideoCall: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }

    IconButton(onClick = { expanded = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = "More")
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        onVoiceCall?.let { call -> MenuItem("Voice call") { expanded = false; call() } }
        onVideoCall?.let { call -> MenuItem("Video call") { expanded = false; call() } }
        MenuItem("Search Messages") { expanded = false; onSearch() }
        MenuItem(if (isMuted) "Unmute Notifications" else "Mute Notifications") {
            expanded = false
            onToggleMute()
        }
        MenuItem("Chat Background") { expanded = false; onChatBackground() }
        MenuItem("Media, Links & Docs") { expanded = false; onOpenMedia() }
        MenuItem("Chat Info") { expanded = false; onChatInfo() }
    }
}

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
    )
}

@Composable
private fun MessageList(
    messages: List<Message>,
    currentUserId: String,
    myLastReadMessageId: String?,
    isLoadingOlder: Boolean,
    isOtherTyping: Boolean,
    typingAvatarUrl: String?,
    typingName: String?,
    /** Group member rows, used to resolve a sender's avatar/name. */
    members: List<ConversationMember>,
    /** 1:1 peer avatar, the last-resort fallback for an incoming sender. */
    peerAvatarUrl: String?,
    /** 1:1 peer name, the last-resort fallback for an incoming sender. */
    peerName: String?,
    /** True for group chats, where the peer fallback must not be used. */
    isGroup: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    onToggleSelect: (Message) -> Unit,
    onRetry: (Message) -> Unit,
    onLongPress: (Message) -> Unit,
    onLongPressAt: (Message, Rect) -> Unit,
    onMediaClick: (Message) -> Unit,
    onReactionClick: (Message, String) -> Unit,
    onReplyClick: (Message) -> Unit,
    onVotePoll: (Message, Int) -> Unit,
    onStopLiveLocation: (Message) -> Unit,
    onCallBack: (Boolean) -> Unit,
    linkPreviews: Map<String, LinkPreview>,
    onRequestLinkPreview: (String) -> Unit,
    onOpenContact: (Message) -> Unit,
    /** Completed voice transcripts keyed by server message id. */
    transcripts: Map<String, String> = emptyMap(),
    /** Server message ids whose transcription is in flight. */
    transcribingIds: Set<String> = emptySet(),
    /** Per-message transcription failures keyed by server message id. */
    transcriptErrors: Map<String, String> = emptyMap(),
    /** Requests a transcript for a voice message. */
    onRequestTranscript: (Message) -> Unit = {},
    /** Local id of the message to flash after a jump-to-message, or null. */
    highlightedLocalId: String? = null,
    /** Server ids the user has bookmarked, so each bubble can show its star. */
    savedMessageIds: Set<String> = emptySet(),
) {
    // Newest at the bottom: reverse the list and use reverseLayout so the view
    // stays pinned to the latest message without manual scroll math.
    val reversed = remember(messages) { messages.asReversed() }

    // The Messenger language states delivery once, in words, under the newest
    // outgoing bubble. Older bubbles keep the compact tick so the list stays
    // quiet; only the row the user is most likely looking at gets a caption.
    val newestOutgoingLocalId = remember(messages, currentUserId) {
        messages.lastOrNull { it.senderId == currentUserId }?.localId
    }

    // The oldest unread incoming message gets the "unread" divider above it.
    val firstUnreadLocalId = remember(messages, myLastReadMessageId, currentUserId) {
        if (myLastReadMessageId == null) {
            null
        } else {
            val readIdx = messages.indexOfFirst {
                it.serverMessageId == myLastReadMessageId ||
                    it.clientMessageId == myLastReadMessageId
            }
            if (readIdx < 0) {
                null
            } else {
                messages.drop(readIdx + 1)
                    .firstOrNull { it.senderId != currentUserId }
                    ?.localId
            }
        }
    }

    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (isOtherTyping) {
            item(key = "typing") {
                TypingIndicator(avatarUrl = typingAvatarUrl, name = typingName)
            }
        }
        items(
            count = reversed.size,
            key = { index -> reversed[index].localId },
        ) { index ->
            val message = reversed[index]
            val isOutgoing = message.senderId == currentUserId
            // Show a date separator when the day changes between adjacent rows.
            val older = reversed.getOrNull(index + 1)
            val showSeparator = older == null ||
                !isSameDay(older.sortTimestamp, message.sortTimestamp)
            val repliedMessage = message.replyToMessageId?.let { id ->
                messages.firstOrNull {
                    it.serverMessageId == id || it.clientMessageId == id
                }
            }
            val showUnreadDivider = message.localId == firstUnreadLocalId

            // Consecutive-message grouping. The list is reversed, so index + 1
            // is the *older* neighbour (drawn above) and index - 1 is the newer
            // one (drawn below).
            val below = reversed.getOrNull(index - 1)
            val sameRunAsAbove = continuesRun(older, message, CONSECUTIVE_MESSAGE_WINDOW_MS)
            // The avatar belongs to the newest message of a run, i.e. the row
            // whose neighbour below belongs to someone else.
            val isRunEnd = endsRun(below, message, CONSECUTIVE_MESSAGE_WINDOW_MS)
            // Prefer the message's denormalised sender fields (correct even for
            // historical senders who left a group), then the member row, then
            // the 1:1 peer.
            val member = members.firstOrNull { it.userId == message.senderId }
            val senderAvatar = when {
                isOutgoing -> null
                else -> message.senderAvatar
                    ?: member?.avatar
                    ?: peerAvatarUrl.takeUnless { isGroup }
            }
            val senderName = message.senderName
                ?: member?.displayName
                ?: if (!isGroup) peerName.orEmpty() else ""

            Column(modifier = Modifier.fillMaxWidth()) {
                // The list is reversed, so a day's first (oldest) message sits at
                // the top of that day's group: the date separator and the unread
                // divider must be drawn *above* the bubble, not below it.
                if (showSeparator) {
                    DateSeparator(epochMillis = message.sortTimestamp)
                }
                if (showUnreadDivider) {
                    UnreadDivider()
                }
                MessageBubble(
                    message = message,
                    isOutgoing = isOutgoing,
                    currentUserId = currentUserId,
                    repliedMessage = repliedMessage,
                    selectionMode = selectionMode,
                    isSelected = message.localId in selectedIds,
                    onToggleSelect = onToggleSelect,
                    onRetry = { onRetry(message) },
                    onMediaClick = onMediaClick,
                    onLongPress = onLongPress,
                    onLongPressAt = onLongPressAt,
                    onReactionClick = onReactionClick,
                    onReplyClick = onReplyClick,
                    onVotePoll = onVotePoll,
                    onStopLiveLocation = onStopLiveLocation,
                    onCallBack = onCallBack,
                    linkPreview = message.text
                        ?.let { app.gagachat.core.common.util.LinkDetector.firstUrl(it) }
                        ?.let { linkPreviews[it] },
                    onRequestLinkPreview = onRequestLinkPreview,
                    onOpenContact = onOpenContact,
                    leadingAvatarUrl = if (isRunEnd) senderAvatar else null,
                    senderName = senderName,
                    showLeadingAvatar = isRunEnd,
                    grouped = sameRunAsAbove,
                    showStatusCaption = isOutgoing && message.localId == newestOutgoingLocalId,
                    highlighted = message.localId == highlightedLocalId,
                    isStarred = message.serverMessageId?.let { it in savedMessageIds } == true,
                    transcript = message.serverMessageId?.let { transcripts[it] },
                    isTranscribing = message.serverMessageId?.let { it in transcribingIds } == true,
                    transcriptError = message.serverMessageId?.let { transcriptErrors[it] },
                    onRequestTranscript = onRequestTranscript,
                )
            }
        }
        if (isLoadingOlder) {
            item(key = "loading_older") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GagaDimens.space12),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.padding(GagaDimens.space8))
                }
            }
        }
    }
}

/** Messages from one sender closer than this are rendered as one visual run. */
private const val CONSECUTIVE_MESSAGE_WINDOW_MS = 5 * 60 * 1000L

/** How long a jumped-to bubble stays highlighted before fading back. */
private const val JUMP_HIGHLIGHT_MS = 1_400L

/** A thin "New messages" rule separating read from unread history. */
@Composable
private fun UnreadDivider() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = "New messages",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = GagaDimens.space8),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }
}

/**
 * "Message info" dialog surfaced from the long-press action sheet (P1). Shows the
 * delivery metadata for a single message \u2014 direction, type, status and the
 * authoritative timestamps \u2014 so a user can inspect exactly when a message was
 * sent, delivered and read.
 */
@Composable
private fun MessageInfoDialog(
    message: Message,
    currentUserId: String,
    onDismiss: () -> Unit,
) {
    val isOutgoing = message.senderId == currentUserId
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        title = { Text("Message info") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            ) {
                MessageInfoLine("Direction", if (isOutgoing) "Sent" else "Received")
                MessageInfoLine("Type", message.type.name.lowercase().replaceFirstChar { it.uppercase() })
                MessageInfoLine("Status", message.status.name.lowercase().replaceFirstChar { it.uppercase() })
                if (message.createdAtClient > 0L) {
                    MessageInfoLine("Sent", formatInfoTimestamp(message.createdAtClient))
                }
                message.createdAtServer?.let {
                    MessageInfoLine("Delivered", formatInfoTimestamp(it))
                }
                message.editedAt?.let {
                    MessageInfoLine("Edited", formatInfoTimestamp(it))
                }
                if (message.isDeleted) {
                    MessageInfoLine("Deleted", "Yes")
                }
                message.serverMessageId?.let { MessageInfoLine("Message ID", it) }
                val body = message.text
                if (message.type == MessageType.TEXT && !body.isNullOrBlank()) {
                    MessageInfoLine("Text", body)
                }
            }
        },
    )
}

@Composable
private fun MessageInfoLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = GagaDimens.space16),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatInfoTimestamp(epochMillis: Long): String {
    val fmt = java.text.SimpleDateFormat("MMM d, yyyy \u00b7 h:mm a", java.util.Locale.getDefault())
    return fmt.format(java.util.Date(epochMillis))
}

private fun isSameDay(a: Long, b: Long): Boolean {
    val calA = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val calB = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return calA.get(java.util.Calendar.YEAR) == calB.get(java.util.Calendar.YEAR) &&
        calA.get(java.util.Calendar.DAY_OF_YEAR) == calB.get(java.util.Calendar.DAY_OF_YEAR)
}

/**
 * Explains what is happening to messages that have not reached the server yet.
 *
 * The wording is deliberately different for the two cases: offline means the
 * message is safe and will go by itself, online means the send is in flight and
 * the user should wait rather than tap send again.
 */
@Composable
private fun QueuedSendBanner(queued: Int, online: Boolean) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudQueue,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = if (online) {
                    if (queued == 1) "Sending 1 message\u2026" else "Sending $queued messages\u2026"
                } else {
                    if (queued == 1) {
                        "You're offline. This message will send automatically when you reconnect."
                    } else {
                        "You're offline. $queued messages will send automatically when you reconnect."
                    }
                },
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
