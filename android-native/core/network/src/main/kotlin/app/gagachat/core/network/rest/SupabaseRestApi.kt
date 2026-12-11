package app.gagachat.core.network.rest

import app.gagachat.core.network.config.SupabaseConfig
import app.gagachat.core.network.dto.BlockRow
import app.gagachat.core.network.dto.ChatPinnedMessageRow
import app.gagachat.core.network.dto.CallHistoryRow
import app.gagachat.core.network.dto.CreateCallResponse
import app.gagachat.core.network.dto.ChatReadRow
import app.gagachat.core.network.dto.ConversationInsert
import app.gagachat.core.network.dto.ConversationRow
import app.gagachat.core.network.dto.DeviceRow
import app.gagachat.core.network.dto.FriendRequestInsert
import app.gagachat.core.network.dto.FriendRequestRow
import app.gagachat.core.network.dto.FriendRequestRpcResult
import app.gagachat.core.network.dto.FriendshipInsert
import app.gagachat.core.network.dto.FriendshipRow
import app.gagachat.core.network.dto.GroupInsert
import app.gagachat.core.network.dto.GroupMemberInsert
import app.gagachat.core.network.dto.GroupMemberRow
import app.gagachat.core.network.dto.GroupRow
import app.gagachat.core.network.dto.MessageInsert
import app.gagachat.core.network.dto.MessageRow
import app.gagachat.core.network.dto.NotificationRow
import app.gagachat.core.network.dto.SavedMessageInsert
import app.gagachat.core.network.dto.SavedMessageRow
import app.gagachat.core.network.dto.UserRow
import app.gagachat.core.network.dto.WalletRow
import app.gagachat.core.network.dto.WalletTransactionRow
import app.gagachat.core.network.dto.LiveKitTokenResponse
import app.gagachat.core.network.session.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * PostgREST access to the LIVE Supabase tables. All calls are authenticated and
 * rely on backend RLS for authorization.
 *
 * Timestamps are passed as ISO-8601 strings (PostgREST timestamptz format).
 */
@Singleton
class SupabaseRestApi @Inject constructor(
    private val client: HttpClient,
    private val config: SupabaseConfig,
    private val sessionStore: SessionStore,
) {

    private fun HttpRequestBuilder.auth() {
        header("apikey", config.anonKey)
        sessionStore.accessToken()?.let { header("Authorization", "Bearer $it") }
    }

    private fun iso(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).toString()

    // Account-wide privacy is saved atomically on the server, never as another
    // account's device preference. RPC returns the resulting merged document.
    suspend fun getAccountPrivacy(): JsonObject = client.post("${config.restUrl}/rpc/gaga_get_privacy") {
        auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject {})
    }.body()

    suspend fun updateAccountPrivacy(patch: JsonObject): JsonObject = client.post("${config.restUrl}/rpc/gaga_save_privacy") {
        auth(); contentType(ContentType.Application.Json)
        setBody(buildJsonObject { put("patch", patch) })
    }.body()

    /**
     * Account-wide chat defaults (`chat_preferences.defaults`).
     *
     * This is the document the server reads when it stamps
     * `messages.expires_at`, so writing only to the device store would leave
     * disappearing messages permanently disabled. The RPC rejects unknown keys
     * and validates `disappearingDefault`, and returns the merged document.
     */
    suspend fun getChatDefaults(): JsonObject = client.post("${config.restUrl}/rpc/gaga_get_chat_defaults") {
        auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject {})
    }.body()

    suspend fun saveChatDefaults(patch: JsonObject): JsonObject =
        client.post("${config.restUrl}/rpc/gaga_save_chat_defaults") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_defaults", patch) })
        }.body()

    /**
     * Per-chat disappearing-message override.
     *
     * Returns the override in seconds, or `null` when this chat inherits the
     * account-wide default. `0` means "never expire in this chat". The RPC
     * checks chat membership before answering, so a stale conversation id
     * fails loudly instead of silently returning a default.
     */
    suspend fun getChatDisappearing(chatId: String): Int? =
        client.post("${config.restUrl}/rpc/gaga_get_chat_disappearing") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_chat_id", chatId) })
        }.body<JsonElement>().jsonPrimitive.contentOrNull?.toIntOrNull()

    /**
     * Writes the per-chat override. Pass `null` to inherit the account default
     * and `0` to disable expiry for this chat. The server rejects any other
     * duration, so the UI cannot persist a value the trigger would misread.
     */
    suspend fun saveChatDisappearing(chatId: String, seconds: Int?): Int? =
        client.post("${config.restUrl}/rpc/gaga_save_chat_disappearing") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_chat_id", chatId)
                put("p_seconds", seconds)
            })
        }.body<JsonElement>().jsonPrimitive.contentOrNull?.toIntOrNull()

    suspend fun validateIncomingCall(callId: String, callerId: String? = null): Boolean =
        client.post("${config.restUrl}/rpc/gaga_validate_call") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("call_id", callId); put("incoming", true); callerId?.let { put("caller", it) } })
        }.body()

    suspend fun routeTextRequest(chatId: String, text: String): Boolean = client.post("${config.restUrl}/rpc/gaga_route_text") {
        auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject { put("chat", chatId); put("body", text) })
    }.body()
    suspend fun getMessageRequests(): List<app.gagachat.core.model.MessageRequest> = client.post("${config.restUrl}/rpc/gaga_message_requests") {
        auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject {})
    }.body()
    suspend fun respondMessageRequest(id: String, action: String) {
        client.post("${config.restUrl}/rpc/gaga_respond_message_request") {
            auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject { put("request_id", id); put("action", action) })
        }
    }

    suspend fun reportChatUser(chatId: String, reason: String) {
        client.post("${config.restUrl}/rpc/gaga_report_chat_user") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("chat", chatId); put("reason", reason) })
        }
    }

    suspend fun isSessionActive(): Boolean = client.post("${config.restUrl}/rpc/gaga_session_active") { auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject {}) }.body()
    suspend fun getAccountSessions(): List<app.gagachat.core.model.AccountSession> = client.post("${config.restUrl}/rpc/gaga_account_sessions") { auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject {}) }.body()
    suspend fun revokeAccountSession(id: String?) {
        client.post("${config.restUrl}/rpc/gaga_revoke_session") { auth(); contentType(ContentType.Application.Json); setBody(buildJsonObject { id?.let { put("session_id", it) } }) }
    }

    // ---- Users ----

    private suspend fun privacyProfiles(ids: List<String>? = null, query: String? = null): List<UserRow> =
        client.post("${config.restUrl}/rpc/gaga_profiles") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                ids?.let { put("ids", kotlinx.serialization.json.JsonArray(it.map { id -> kotlinx.serialization.json.JsonPrimitive(id) })) }
                query?.let { put("q", it) }
            })
        }.body()

    suspend fun getUsers(ids: List<String>): List<UserRow> =
        if (ids.isEmpty()) emptyList() else ids.distinct().chunked(200).flatMap { privacyProfiles(ids = it) }

    suspend fun getUser(id: String): UserRow? = privacyProfiles(ids = listOf(id)).firstOrNull()

    suspend fun searchUsers(query: String, limit: Int = 30): List<UserRow> =
        if (query.isBlank()) emptyList() else privacyProfiles(query = query.trim().take(128)).take(limit)

    suspend fun upsertUser(row: UserRow) {
        client.post("${config.restUrl}/users") {
            auth()
            parameter("on_conflict", "id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(row)
        }
    }

    /**
     * Pre-flight check for the profile-setup screen: returns true when [username]
     * is free to claim. The current user is excluded so re-saving your own handle
     * is never reported as a conflict. The backend still enforces the unique
     * constraint (`users_username_key`) as the source of truth.
     */
    suspend fun isUsernameAvailable(username: String): Boolean = client.post("${config.restUrl}/rpc/gaga_username_available") {
        auth(); contentType(ContentType.Application.Json)
        setBody(buildJsonObject { put("candidate", username.trim()) })
    }.body()


    // ---- Private contact remarks ----
    // Client never queries other owners: all reads and writes additionally
    // require RLS owner_id=auth.uid() and an active Supabase session.
    suspend fun getContactRemarks(ownerId: String): List<JsonObject> =
        client.get("${config.restUrl}/gaga_contact_remarks") {
            auth()
            parameter("select", "contact_user_id,alias,mobile,tags,remark")
            parameter("owner_id", "eq.$ownerId")
            parameter("limit", 500)
        }.body()

    suspend fun saveContactRemark(
        ownerId: String, contactId: String, alias: String, mobile: String,
        tags: List<String>, remark: String,
    ) {
        client.post("${config.restUrl}/gaga_contact_remarks") {
            auth()
            parameter("on_conflict", "owner_id,contact_user_id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("owner_id", ownerId)
                put("contact_user_id", contactId)
                put("alias", alias.take(64))
                put("mobile", mobile.take(40))
                put("tags", kotlinx.serialization.json.JsonArray(tags.take(16).map {
                    kotlinx.serialization.json.JsonPrimitive(it.take(32))
                }))
                put("remark", remark.take(1200))
            })
        }
    }

    // ---- Chats (conversations) ----

    suspend fun getConversations(limit: Int, offset: Int): List<ConversationRow> =
        client.post("${config.restUrl}/rpc/gaga_visible_chats") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_limit", limit)
                put("p_offset", offset)
            })
        }.body()

    suspend fun getConversationsUpdatedSince(since: Long, limit: Int, offset: Int = 0): List<ConversationRow> =
        client.post("${config.restUrl}/rpc/gaga_visible_chats") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_limit", limit)
                put("p_offset", offset)
                put("p_since", iso(since))
            })
        }.body()

    suspend fun getHiddenConversationIds(): List<String> {
        val rows: List<kotlinx.serialization.json.JsonObject> =
            client.post("${config.restUrl}/rpc/gaga_hidden_chats") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {})
            }.body()
        return rows.mapNotNull { row ->
            (row["chat_id"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        }
    }

    suspend fun getConversation(id: String): ConversationRow? =
        client.get("${config.restUrl}/chats") {
            auth()
            parameter("select", "*")
            parameter("id", "eq.$id")
            parameter("limit", 1)
        }.body<List<ConversationRow>>().firstOrNull()

    /** Find an existing direct chat containing exactly these two members. */
    suspend fun findDirectConversation(userA: String, userB: String): ConversationRow? =
        client.get("${config.restUrl}/chats") {
            auth()
            parameter("select", "*")
            parameter("type", "eq.direct")
            parameter("participants", "cs.{$userA,$userB}")
            parameter("limit", 1)
        }.body<List<ConversationRow>>().firstOrNull()

    suspend fun insertConversation(row: ConversationInsert): ConversationRow =
        client.post("${config.restUrl}/chats") {
            auth()
            header("Prefer", "return=representation")
            contentType(ContentType.Application.Json)
            setBody(row)
        }.body<List<ConversationRow>>().first()

    suspend fun updateConversationFlags(
        id: String,
        pinned: Boolean? = null,
        muted: Boolean? = null,
        archived: Boolean? = null,
        unreadCount: Int? = null,
    ) {
        // Pin/mute/archive are per-user preferences. They must never mutate the
        // shared chat row because that would change another participant's UI.
        if (pinned != null || muted != null || archived != null) {
            client.post("${config.restUrl}/rpc/gaga_save_chat_settings") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("p_chat_id", id)
                    pinned?.let { put("p_pinned", it) }
                    muted?.let { put("p_muted", it) }
                    archived?.let { put("p_archived", it) }
                })
            }
        }
        // Unread state is derived from the caller's chat_reads marker. The only
        // client-side override currently supported is marking the chat read.
        if (unreadCount == 0) {
            client.post("${config.restUrl}/rpc/mark_chat_read") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("p_chat_id", id) })
            }
        }
    }

    /** Update a conversation's display metadata (title/avatar/description). */
    suspend fun updateConversationMeta(
        id: String,
        title: String? = null,
        avatar: String? = null,
        description: String? = null,
    ) {
        val body = buildJsonObject {
            title?.let { put("name", it) }
            avatar?.let { put("avatar", it) }
            description?.let { put("description", it) }
        }
        if (body.isEmpty()) return
        client.patch("${config.restUrl}/chats") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }

    /**
     * Hides a conversation for the current user without deleting the shared chat.
     * A later chat update/new message makes it visible again server-side.
     */
    suspend fun deleteConversation(id: String) {
        client.post("${config.restUrl}/rpc/gaga_hide_chat") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_chat_id", id) })
        }
    }

    /** Explicitly re-opens a previously hidden chat (e.g. from a profile/deep link). */
    suspend fun unhideConversation(id: String) {
        client.post("${config.restUrl}/rpc/gaga_unhide_chat") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_chat_id", id) })
        }
    }

    // ---- Messages ----

    suspend fun getAccountDirectory(kind: String, query: String, offset: Int = 0): List<UserRow> =
        client.post("${config.restUrl}/rpc/gaga_account_directory") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_kind", kind); put("p_query", query.take(120))
                put("p_offset", offset.coerceAtLeast(0)); put("p_limit", 40)
            })
        }.body()

    suspend fun requestAccountVerification(kind: String, organization: String, website: String) {
        client.post("${config.restUrl}/rpc/gaga_request_account_verification") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_kind", kind); put("p_organization", organization.trim()); put("p_website", website.trim())
            })
        }
    }

    /** Cross-chat attachment search; existing message RLS enforces membership and session validity. */
    suspend fun searchAttachments(query: String, offset: Int = 0, limit: Int = 40): List<MessageRow> {
        val safe = query.take(120).map { if (it in "*,()%_\\\"" || it.isISOControl()) ' ' else it }.joinToString("").trim()
        return client.get("${config.restUrl}/messages") {
            auth()
            parameter("select", "*")
            parameter("type", "in.(file,audio)")
            parameter("or", "(destroyed.is.null,destroyed.eq.false)")
            parameter("media_url", "not.is.null")
            if (safe.isNotEmpty()) parameter("content", "ilike.*$safe*")
            parameter("order", "created_at.desc,id.desc")
            parameter("offset", offset.coerceAtLeast(0))
            parameter("limit", limit.coerceIn(1, 100))
        }.body()
    }

    suspend fun getMessages(
        conversationId: String,
        limit: Int,
        beforeTimestamp: Long? = null,
    ): List<MessageRow> = client.get("${config.restUrl}/messages") {
        auth()
        parameter("select", "*")
        parameter("chat_id", "eq.$conversationId")
        beforeTimestamp?.let { parameter("created_at", "lt.${iso(it)}") }
        parameter("order", "created_at.desc")
        parameter("limit", limit)
    }.body()

    /**
     * Re-reads specific messages by primary key.
     *
     * Live-location shares mutate `metadata` (lat/lng/live_updated_at) without
     * changing `created_at`, so [getMessagesSince] can never observe them. This
     * is the reconciliation path for metadata updates missed while the realtime
     * socket was down.
     */
    suspend fun getMessagesByIds(ids: List<String>): List<MessageRow> {
        if (ids.isEmpty()) return emptyList()
        return client.get("${config.restUrl}/messages") {
            auth()
            parameter("select", "*")
            parameter("id", "in.(${ids.joinToString(",")})")
        }.body()
    }

    suspend fun getMessagesSince(conversationId: String, since: Long, limit: Int, offset: Int = 0): List<MessageRow> =
        client.get("${config.restUrl}/messages") {
            auth()
            parameter("select", "*")
            parameter("chat_id", "eq.$conversationId")
            parameter("created_at", "gte.${iso(since)}")
            parameter("order", "created_at.asc,id.asc")
            parameter("offset", offset)
            parameter("limit", limit)
        }.body()

    /**
     * F22: server-backed in-conversation text search. Uses PostgREST's `ilike`
     * filter so matches are found across the *entire* history, not just the pages
     * already cached on the device. Wildcards/specials are stripped from the
     * query so user input can't break the filter expression.
     */
    suspend fun searchMessages(
        conversationId: String,
        query: String,
        limit: Int = 50,
    ): List<MessageRow> {
        val safe = query
            .replace(",", " ")
            .replace("(", " ")
            .replace(")", " ")
            .replace("*", " ")
            .trim()
        if (safe.isEmpty()) return emptyList()
        return client.get("${config.restUrl}/messages") {
            auth()
            parameter("select", "*")
            parameter("chat_id", "eq.$conversationId")
            // The LIVE `messages` table stores the body in `content` (mapped to
            // `text` only in the domain/DTO layer). Filtering on `text` produced a
            // PostgREST 400 ("column messages.text does not exist"), so F22 search
            // always returned nothing. Verified against the live schema.
            parameter("content", "ilike.*$safe*")
            parameter("order", "created_at.desc")
            parameter("limit", limit)
        }.body()
    }

    suspend fun getMessageByLocalId(localId: String): MessageRow? =
        client.get("${config.restUrl}/messages") {
            auth()
            parameter("select", "*")
            parameter("local_id", "eq.$localId")
            parameter("limit", 1)
        }.body<List<MessageRow>>().firstOrNull()

    /**
     * Idempotent insert. PostgREST cannot target the partial unique index on
     * `local_id`, so we first check for an existing row and return it if present.
     */
    suspend fun reconcileTextMessage(payload: MessageInsert): MessageRow {
        require(payload.type == "text" && payload.text != null) {
            "Atomic text reconciliation accepts text messages only."
        }
        client.post("${config.restUrl}/rpc/send_message") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_chat_id", payload.conversationId)
                put("p_content", payload.text)
                put("p_type", "text")
                put("p_media_url", payload.mediaUrl)
                put("p_reply_to", payload.replyToMessageId)
                put("p_local_id", payload.clientMessageId)
                put("p_metadata", payload.metadata ?: JsonObject(emptyMap()))
            })
        }.body<String>()
        return getMessageByLocalId(payload.clientMessageId)
            ?: throw IllegalStateException("Message reconciliation returned no row for local id ${payload.clientMessageId}")
    }

    suspend fun insertMessage(payload: MessageInsert): MessageRow {
        // Text messages use a database-side atomic idempotency operation. Media
        // and structured message types retain their existing REST insert path.
        if (payload.type == "text" && payload.text != null && payload.mediaUrl == null && payload.mediaUrls.isNullOrEmpty()) {
            return reconcileTextMessage(payload)
        }
        getMessageByLocalId(payload.clientMessageId)?.let { existing ->
            require(existing.conversationId == payload.conversationId && existing.senderId == payload.senderId &&
                existing.type == payload.type && existing.text == payload.text) {
                "Message idempotency key was reused with a different payload."
            }
            return existing
        }
        return try {
            val rows: List<MessageRow> = client.post("${config.restUrl}/messages") {
                auth()
                header("Prefer", "return=representation")
                contentType(ContentType.Application.Json)
                setBody(payload)
            }.body()
            rows.firstOrNull()
                ?: getMessageByLocalId(payload.clientMessageId)?.also { existing ->
                    require(existing.conversationId == payload.conversationId && existing.senderId == payload.senderId &&
                        existing.type == payload.type && existing.text == payload.text) {
                        "Message idempotency key was reused with a different payload."
                    }
                }
                ?: throw IllegalStateException("Message insert returned no row for local id ${payload.clientMessageId}")
        } catch (failure: Throwable) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            // Concurrent retries may race on the server's unique local_id index.
            // Re-read after the conflict and accept only an identical replay.
            val existing = runCatching { getMessageByLocalId(payload.clientMessageId) }.getOrNull()
            if (existing != null && existing.conversationId == payload.conversationId &&
                existing.senderId == payload.senderId && existing.type == payload.type && existing.text == payload.text) {
                existing
            } else {
                throw failure
            }
        }
    }

    suspend fun updateMessageText(id: String, text: String) {
        client.patch("${config.restUrl}/messages") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(kotlinx.serialization.json.buildJsonObject {
                put("content", kotlinx.serialization.json.JsonPrimitive(text))
                put("edited", kotlinx.serialization.json.JsonPrimitive(true))
            })
        }
    }

    suspend fun deleteMessage(id: String) {
        client.patch("${config.restUrl}/messages") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(kotlinx.serialization.json.buildJsonObject {
                put("content", kotlinx.serialization.json.JsonNull)
                put("destroyed", kotlinx.serialization.json.JsonPrimitive(true))
                put("media_url", kotlinx.serialization.json.JsonNull)
                put("media_urls", kotlinx.serialization.json.JsonNull)
            })
        }
    }

    suspend fun updateMessageDelivery(id: String, status: String, deliveredAt: Long?, readAt: Long?) {
        val body = buildJsonObject {
            put("delivery_status", status)
            deliveredAt?.let { put("delivered_at", iso(it)) }
            readAt?.let { put("read_at", iso(it)) }
        }
        client.patch("${config.restUrl}/messages") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
    }

    /**
     * Lightweight presence write: patches only the live-status columns on the
     * `users` row (never touches the rest of the profile) so peers can render
     * online/last-seen without a full upsert clobbering unrelated fields.
     */
    suspend fun updateUserPresence(userId: String, isOnline: Boolean, lastSeen: Long) {
        client.patch("${config.restUrl}/users") {
            auth()
            parameter("id", "eq.$userId")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(
                mapOf(
                    "status" to if (isOnline) "online" else "offline",
                    "last_seen" to iso(lastSeen),
                ),
            )
        }
    }

    suspend fun updateMessageReactions(id: String, reactions: JsonObject) {
        client.patch("${config.restUrl}/messages") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(mapOf("reactions" to reactions))
        }
    }

    /**
     * Patches only the `metadata` jsonb column on a message. Used by live-location
     * updates (fresh coordinates + expiry) and poll edits, so the rest of the row
     * (content, media, reactions) is never clobbered.
     */
    suspend fun updateMessageMetadata(id: String, metadata: JsonObject) {
        client.patch("${config.restUrl}/messages") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(mapOf("metadata" to metadata))
        }
    }

    // ---- Chat reads ----

    suspend fun upsertChatRead(row: ChatReadRow) {
        client.post("${config.restUrl}/chat_reads") {
            auth()
            parameter("on_conflict", "chat_id,user_id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(row)
        }
    }

    suspend fun getChatReads(chatIds: List<String>): List<ChatReadRow> {
        if (chatIds.isEmpty()) return emptyList()
        return client.get("${config.restUrl}/chat_reads") {
            auth()
            parameter("select", "*")
            parameter("chat_id", "in.(${chatIds.joinToString(",")})")
        }.body()
    }

    // ---- Calls ----

    /**
     * Creates a call through the authenticated server boundary. The Edge Function
     * validates the caller, conversation membership, block state and busy state,
     * then returns the canonical call/room ids used throughout the app.
     */
    suspend fun createCall(
        conversationId: String,
        calleeId: String,
        type: String,
    ): CreateCallResponse = client.post("${config.functionsUrl}/create-call") {
        auth()
        contentType(ContentType.Application.Json)
        setBody(
            mapOf(
                "chat_id" to conversationId,
                "callee_id" to calleeId,
                "type" to type,
            ),
        )
    }.body()

    /**
     * Requests a short-lived LiveKit access token for [room] for the signed-in
     * user. The server cryptographically verifies the Supabase session, checks
     * that the caller is a participant of the call, and mints the JWT with the
     * LiveKit API secret — which never leaves the server.
     */
    suspend fun getLiveKitToken(
        room: String,
        userId: String,
        userName: String,
    ): LiveKitTokenResponse =
        client.get("${config.functionsUrl}/livekit-token") {
            auth()
            parameter("room", room)
            // Keep '-' so the identity matches the caller's Supabase user id
            // (a UUID) exactly; the Edge Function authorises the raw id.
            parameter("user", userId.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(64))
            parameter("name", userName.take(80))
        }.body()

    suspend fun insertCallHistory(row: CallHistoryRow): CallHistoryRow =
        client.post("${config.restUrl}/call_history") {
            auth()
            header("Prefer", "return=representation")
            contentType(ContentType.Application.Json)
            setBody(row)
        }.body<List<CallHistoryRow>>().first()

    /**
     * Never revive a call whose terminal state was already persisted.
     *
     * The allowed source set mirrors `gaga_touch_call()` in
     * `20261013000000_call_lifecycle_rpcs.sql`: every non-terminal state. It must
     * include `accepted` and `reconnecting` — the callee's accept RPC writes
     * `accepted`, and a mid-call network blip writes `reconnecting`; without them
     * the transition to `connected` was silently dropped, so the row stayed
     * `accepted`/`reconnecting` forever and the answered call never got its
     * duration (CALL-08). Terminal states (ended/missed/declined/rejected/busy/
     * failed) are still excluded so a finished call can never be revived.
     */
    suspend fun markCallConnected(id: String) {
        client.patch("${config.restUrl}/call_history") {
            auth()
            parameter("id", "eq.$id")
            parameter("status", "in.(calling,ringing,connecting,connected,accepted,reconnecting)")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("status", "connected") })
        }
    }

    suspend fun updateCallHistory(
        id: String,
        status: String,
        endedAt: Long,
        duration: Long?,
    ) {
        client.patch("${config.restUrl}/call_history") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("status", if (status == "rejected") "declined" else status)
                    put("ended_at", iso(endedAt))
                    // `call_history.duration` is stored in seconds.
                    duration?.let { put("duration", (it / 1_000L).coerceAtLeast(0L)) }
                },
            )
        }
    }

    suspend fun getCallHistory(limit: Int): List<CallHistoryRow> =
        client.get("${config.restUrl}/call_history") {
            auth()
            parameter("select", "*")
            parameter("order", "started_at.desc.nullslast,created_at.desc")
            parameter("limit", limit)
        }.body()

    /**
     * Adds [userId] to a live call's participant list (roadmap §6).
     *
     * The RPC re-checks every precondition server-side (call still live, caller
     * already a participant, invitee is a chat member, no block either way), so
     * the returned list is authoritative. Appending to `call_history` is enough
     * for the invitee to get a LiveKit token: `livekit-token` already authorizes
     * any id in `participant_ids`.
     */
    suspend fun addCallParticipant(callId: String, userId: String): List<String> {
        val result = client.post("${config.restUrl}/rpc/gaga_call_add_participant") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("p_call_id", callId)
                    put("p_user_id", userId)
                },
            )
        }.body<JsonObject>()
        val error = result["error"]?.jsonPrimitive?.contentOrNull
        if (error != null) throw CallParticipantException.fromWire(error)
        return (result["participant_ids"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: emptyList()
    }

    // ---- Devices ----

    /**
     * Registers/refreshes this install's FCM token in a single atomic upsert.
     *
     * Production has UNIQUE(user_id, device_id), verified on 2026-10-12.
     * Read-then-write used to race after token rotation. Never modify the
     * server's revoked_at flag: explicit device revocation must remain in force
     * until a separately authenticated device-restoration flow authorizes it.
     */
    suspend fun unregisterCurrentDevice(deviceId: String) {
        val me = sessionStore.userId() ?: return
        client.delete("${config.restUrl}/user_devices") {
            auth()
            parameter("user_id", "eq.$me")
            parameter("device_id", "eq.$deviceId")
        }
    }

    suspend fun upsertDevice(row: DeviceRow) {
        check(row.userId == sessionStore.userId()) { "Device owner changed during registration" }
        check(row.pushToken?.isNotBlank() == true) { "FCM token must not be empty" }
        check(row.deviceId.isNotBlank()) { "Device identifier must not be empty" }
        val payload = buildJsonObject {
            put("user_id", row.userId)
            put("device_id", row.deviceId)
            put("push_token", row.pushToken)
            put("platform", row.platform)
            row.deviceName?.let { put("device_name", it) }
            row.appVersion?.let { put("app_version", it) }
            put("last_seen_at", iso(row.lastSeenAt ?: System.currentTimeMillis()))
        }
        client.post("${config.restUrl}/user_devices") {
            auth()
            parameter("on_conflict", "user_id,device_id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(payload)
        }
    }

    // ---- Blocks ----

    suspend fun getBlocks(ownerId: String): List<BlockRow> =
        client.get("${config.restUrl}/blocked_users") {
            auth()
            parameter("select", "*")
            parameter("blocker_id", "eq.$ownerId")
        }.body()

    suspend fun upsertBlock(row: BlockRow) {
        client.post("${config.restUrl}/blocked_users") {
            auth()
            parameter("on_conflict", "blocker_id,blocked_id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(row)
        }
    }

    suspend fun deleteBlock(ownerId: String, targetId: String) {
        client.delete("${config.restUrl}/blocked_users") {
            auth()
            parameter("blocker_id", "eq.$ownerId")
            parameter("blocked_id", "eq.$targetId")
        }
    }

    // ---- Account-scoped Favorite Friends ----
    // RLS restricts reads and writes to the authenticated owner; INSERT policy
    // additionally requires a live friendship. Never treat a local save as sync.
    suspend fun getFavoriteFriendIds(ownerId: String): Set<String> =
        client.get("${config.restUrl}/favorite_friends") {
            auth()
            parameter("select", "friend_id")
            parameter("user_id", "eq.$ownerId")
        }.body<List<FavoriteFriendRow>>().map { it.friendId }.toSet()

    suspend fun setFavoriteFriend(ownerId: String, friendId: String, favorite: Boolean) {
        if (favorite) {
            client.post("${config.restUrl}/favorite_friends") {
                auth()
                parameter("on_conflict", "user_id,friend_id")
                header("Prefer", "resolution=ignore-duplicates,return=minimal")
                contentType(ContentType.Application.Json)
                setBody(mapOf("user_id" to ownerId, "friend_id" to friendId))
            }
        } else {
            client.delete("${config.restUrl}/favorite_friends") {
                auth()
                parameter("user_id", "eq.$ownerId")
                parameter("friend_id", "eq.$friendId")
            }
        }
    }

    // ---- Friendships ----

    suspend fun getFriendships(userId: String): List<FriendshipRow> =
        client.get("${config.restUrl}/friendships") {
            auth()
            parameter("select", "*")
            parameter("user_id", "eq.$userId")
        }.body()

    suspend fun insertFriendship(row: FriendshipInsert) {
        client.post("${config.restUrl}/friendships") {
            auth()
            // friendships has UNIQUE(user_id, friend_id); ignore duplicates so
            // accepting a request twice (or re-adding) is idempotent, not a 409.
            parameter("on_conflict", "user_id,friend_id")
            header("Prefer", "resolution=ignore-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(row)
        }
    }

    suspend fun deleteFriendship(userId: String, friendId: String) {
        client.delete("${config.restUrl}/friendships") {
            auth()
            parameter("user_id", "eq.$userId")
            parameter("friend_id", "eq.$friendId")
        }
    }

    /** Best-effort, authenticated friend push after a committed transition.
     * Service-side checks prevent a client from claiming another actor's event.
     * Failing FCM must never roll back a valid friend request.
     */
    suspend fun dispatchFriendEvent(requestId: String, type: String) {
        require(type == "friend_request" || type == "friend_accepted")
        client.post("${config.functionsUrl}/friend-event-push") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("request_id", requestId)
                put("type", type)
            })
        }
    }

    // ---- Friend requests ----

    suspend fun getFriendRequests(userId: String): List<FriendRequestRow> =
        client.get("${config.restUrl}/friend_requests") {
            auth()
            parameter("select", "*")
            parameter("or", "(from_user_id.eq.$userId,to_user_id.eq.$userId)")
            parameter("order", "created_at.desc")
        }.body()

    suspend fun insertFriendRequest(row: FriendRequestInsert): FriendRequestRow =
        client.post("${config.restUrl}/friend_requests") {
            auth()
            header("Prefer", "return=representation")
            contentType(ContentType.Application.Json)
            setBody(row)
        }.body<List<FriendRequestRow>>().first()

    suspend fun updateFriendRequestStatus(id: String, status: String) {
        client.patch("${config.restUrl}/friend_requests") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(mapOf("status" to status))
        }
    }

    /**
     * Atomic friend-request lifecycle (see
     * `20261014000000_friend_request_lifecycle_rpcs.sql`). Each call moves the
     * status change and both symmetric friendship edges into one database
     * transaction so two accounts always observe the same state. The RPC returns
     * a jsonb object carrying either `status` or `error`; callers fall back to the
     * legacy multi-call path when the function has not been deployed yet
     * (detected via [app.gagachat.core.network.error.RpcAvailability]).
     */
    suspend fun acceptFriendRequestRpc(requestId: String): FriendRequestRpcResult =
        client.post("${config.restUrl}/rpc/gaga_accept_friend_request") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_request_id", requestId) })
        }.body()

    suspend fun declineFriendRequestRpc(requestId: String): FriendRequestRpcResult =
        client.post("${config.restUrl}/rpc/gaga_decline_friend_request") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_request_id", requestId) })
        }.body()

    suspend fun cancelFriendRequestRpc(requestId: String): FriendRequestRpcResult =
        client.post("${config.restUrl}/rpc/gaga_cancel_friend_request") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_request_id", requestId) })
        }.body()

    private fun HttpRequestBuilder.walletAuth(userId: String) {
        if (sessionStore.userId() != userId) throw kotlinx.coroutines.CancellationException("Wallet account changed")
        val token = sessionStore.accessToken() ?: throw kotlinx.coroutines.CancellationException("Signed out")
        if (sessionStore.userId() != userId) throw kotlinx.coroutines.CancellationException("Wallet account changed")
        header("apikey", config.anonKey); header("Authorization", "Bearer $token")
    }

    suspend fun externalWallets(userId: String): List<app.gagachat.core.model.ExternalWallet> =
        client.get("${config.restUrl}/gaga_external_wallets") {
            walletAuth(userId); parameter("user_id", "eq.$userId"); parameter("order", "created_at.desc"); parameter("limit", 10)
        }.body()

    suspend fun addExternalWallet(network: String, address: String, label: String, userId: String): app.gagachat.core.model.ExternalWallet =
        client.post("${config.restUrl}/rpc/gaga_add_external_wallet") {
            walletAuth(userId); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_network", network); put("p_address", address); put("p_label", label) })
        }.body()

    suspend fun removeExternalWallet(id: String, userId: String) {
        client.delete("${config.restUrl}/gaga_external_wallets") { walletAuth(userId); parameter("id", "eq.$id"); parameter("user_id", "eq.$userId") }
    }

    suspend fun chainSnapshot(id: String, userId: String): app.gagachat.core.model.ChainSnapshot =
        client.post("${config.functionsUrl}/chain-wallet") { walletAuth(userId); parameter("id", id) }.body()

    // ---- Wallet ----

    suspend fun getWallet(userId: String): WalletRow? =
        client.get("${config.restUrl}/wallets") {
            auth()
            parameter("select", "*")
            parameter("user_id", "eq.$userId")
            parameter("limit", 1)
        }.body<List<WalletRow>>().firstOrNull()

    /** Creates only the signed-in user's wallet without client balance writes. */
    suspend fun ensureWallet(): WalletRow =
        client.post("${config.restUrl}/rpc/ensure_wallet") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {})
        }.body()

    /**
     * Reads the append-only `wallet_transactions` ledger for [userId], newest
     * first. This is the authoritative wallet history; the client must never
     * derive history from (or write to) the legacy `wallets.transactions` jsonb
     * column.
     */
    suspend fun getWalletTransactions(
        userId: String,
        limit: Int = 100,
        offset: Int = 0,
    ): List<WalletTransactionRow> =
        client.get("${config.restUrl}/wallet_transactions") {
            auth()
            parameter("select", "*")
            parameter("user_id", "eq.$userId")
            // CoinActivity uses integer units; never mix fractional fiat/crypto rows.
            parameter("currency", "eq.coins")
            // Stable total order: created_at alone can tie for same-second rows,
            // which would let a paged read skip or duplicate an entry.
            parameter("order", "created_at.desc,id.desc")
            parameter("limit", limit)
            if (offset > 0) parameter("offset", offset)
        }.body()

    /**
     * Atomically transfers [amount] coins from the signed-in user to [toUserId]
     * via the server-side `wallet_transfer` RPC. The server validates the balance
     * (and block status) and commits the debit + credit in a single transaction,
     * so concurrent transfers cannot double-spend and a failed credit cannot lose
     * the sender's coins. Returns `false` when the balance is insufficient.
     *
     * [idempotencyKey] makes the call safe to retry: the server records it on the
     * sender's ledger row and replays with the same key become a no-op. Callers
     * must retain that key across retries; a new key represents a new transfer.
     */
    suspend fun transferCoins(
        toUserId: String,
        amount: Long,
        note: String?,
        idempotencyKey: String? = null,
    ): Boolean =
        client.post("${config.restUrl}/rpc/wallet_transfer") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("p_to_user_id", toUserId)
                    put("p_amount", amount)
                    // The RPC only accepts the exact literals 'USD' / 'BDT' / 'coins'.
                    put("p_currency", "coins")
                    put("p_description", note.orEmpty())
                    if (!idempotencyKey.isNullOrBlank()) put("p_idempotency_key", idempotencyKey)
                },
            )
        }.body()

    /**
     * Creates a *pending* top-up intent via the server-side `create_topup_intent`
     * RPC and returns its id. This deliberately does NOT change the balance: the
     * wallet is only credited by `credit_wallet_from_settlement`, which runs as
     * `service_role` after a payment provider settlement has been verified. The
     * client can never credit itself.
     */
    suspend fun createTopUpIntent(
        amount: Long,
        currency: String = "coins",
        provider: String? = null,
        idempotencyKey: String? = null,
    ): String =
        client.post("${config.restUrl}/rpc/create_topup_intent") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("p_amount", amount)
                    put("p_currency", currency)
                    if (!provider.isNullOrBlank()) put("p_provider", provider)
                    if (!idempotencyKey.isNullOrBlank()) put("p_idempotency_key", idempotencyKey)
                },
            )
        }.body()

    // ---- Groups ----

    suspend fun getGroupsForUser(userId: String): List<GroupRow> {
        val memberships = client.get("${config.restUrl}/group_members") {
            auth()
            parameter("select", "id,group_id,user_id,role,joined_at")
            parameter("user_id", "eq.$userId")
        }.body<List<GroupMemberRow>>()
        val ids = memberships.map { it.groupId }.distinct()
        if (ids.isEmpty()) return emptyList()
        return client.get("${config.restUrl}/groups") {
            auth()
            parameter("select", "*")
            parameter("id", "in.(${ids.joinToString(",")})")
            parameter("order", "updated_at.desc")
        }.body()
    }

    suspend fun getGroup(id: String): GroupRow? =
        client.get("${config.restUrl}/groups") {
            auth()
            parameter("select", "*")
            parameter("id", "eq.$id")
            parameter("limit", 1)
        }.body<List<GroupRow>>().firstOrNull()

    /**
     * Announcements-only mode for a group. Members can read it (the composer
     * needs it to decide whether to disable itself); only owners and admins can
     * write it, which the RPC enforces independently of the UI.
     */
    suspend fun getGroupAnnouncements(groupId: String): Boolean =
        client.post("${config.restUrl}/rpc/gaga_group_announcements") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_group_id", groupId) })
        }.body<JsonElement>().jsonPrimitive.booleanOrNull ?: false

    suspend fun setGroupAnnouncements(groupId: String, enabled: Boolean): Boolean =
        client.post("${config.restUrl}/rpc/gaga_group_set_announcements") {
            auth(); contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_group_id", groupId)
                put("p_enabled", enabled)
            })
        }.body<JsonElement>().jsonPrimitive.booleanOrNull ?: false

    // ---- Group events -------------------------------------------------------

    /** All events for a group, ordered by start time (server-side). */
    suspend fun getGroupEvents(groupId: String): List<app.gagachat.core.network.dto.GroupEventRow> =
        client.post("${config.restUrl}/rpc/gaga_group_events") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_group_id", groupId) })
        }.body()

    /**
     * Creates an event. Times cross the wire as ISO-8601 because PostgREST maps
     * `timestamptz` from a string; the RPC validates ordering and title length.
     */
    suspend fun createGroupEvent(
        groupId: String,
        title: String,
        startsAtMillis: Long,
        endsAtMillis: Long? = null,
        description: String? = null,
        location: String? = null,
    ): app.gagachat.core.network.dto.GroupEventRow =
        client.post("${config.restUrl}/rpc/gaga_group_event_create") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_group_id", groupId)
                put("p_title", title)
                put("p_starts_at", java.time.Instant.ofEpochMilli(startsAtMillis).toString())
                endsAtMillis?.let { put("p_ends_at", java.time.Instant.ofEpochMilli(it).toString()) }
                description?.let { put("p_description", it) }
                location?.let { put("p_location", it) }
            })
        }.body()

    /** Sets the caller's RSVP and returns the full updated map. */
    suspend fun rsvpGroupEvent(eventId: String, status: String): Map<String, String> =
        client.post("${config.restUrl}/rpc/gaga_group_event_rsvp") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_event_id", eventId)
                put("p_status", status)
            })
        }.body()

    /** Deletes an event (creator or group admin only). */
    suspend fun deleteGroupEvent(eventId: String): Boolean =
        client.post("${config.restUrl}/rpc/gaga_group_event_delete") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_event_id", eventId) })
        }.body<JsonElement>().jsonPrimitive.booleanOrNull ?: false

    suspend fun createGroupAtomic(
        id: String,
        name: String,
        description: String?,
        memberIds: List<String>,
        circleType: app.gagachat.core.model.CircleType = app.gagachat.core.model.CircleType.GENERAL,
    ) {
        val members = kotlinx.serialization.json.JsonArray(
            memberIds.distinct().map { kotlinx.serialization.json.JsonPrimitive(it) },
        )
        try {
            client.post("${config.restUrl}/rpc/gaga_group_create") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("p_group_id", id)
                    put("p_name", name)
                    description?.let { put("p_description", it) }
                    put("p_circle_type", circleType.name.lowercase())
                    put("p_member_ids", members)
                })
            }
        } catch (missing: ResponseException) {
            // A project that predates the circle-aware migration only exposes the
            // original 4-argument RPC. Retrying without the circle parameter keeps
            // group creation working until the migration is applied.
            if (missing.response.status.value != 404) throw missing
            client.post("${config.restUrl}/rpc/gaga_group_create") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("p_group_id", id)
                    put("p_name", name)
                    description?.let { put("p_description", it) }
                    put("p_member_ids", members)
                })
            }
        }
    }

    suspend fun updateGroupAtomic(
        id: String,
        name: String?,
        description: String?,
        avatar: String?,
        circleType: app.gagachat.core.model.CircleType? = null,
    ) {
        if (name == null && description == null && avatar == null && circleType == null) return
        try {
            client.post("${config.restUrl}/rpc/gaga_group_update") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("p_group_id", id)
                    name?.let { put("p_name", it) }
                    description?.let { put("p_description", it) }
                    avatar?.let { put("p_avatar", it) }
                    circleType?.let { put("p_circle_type", it.name.lowercase()) }
                })
            }
        } catch (missing: ResponseException) {
            if (missing.response.status.value != 404) throw missing
            client.post("${config.restUrl}/rpc/gaga_group_update") {
                auth()
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject {
                    put("p_group_id", id)
                    name?.let { put("p_name", it) }
                    description?.let { put("p_description", it) }
                    avatar?.let { put("p_avatar", it) }
                })
            }
        }
    }

    suspend fun addGroupMemberAtomic(groupId: String, userId: String) {
        client.post("${config.restUrl}/rpc/gaga_group_add_member") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_group_id", groupId)
                put("p_user_id", userId)
            })
        }
    }

    suspend fun removeGroupMemberAtomic(groupId: String, userId: String) {
        client.post("${config.restUrl}/rpc/gaga_group_remove_member") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_group_id", groupId)
                put("p_user_id", userId)
            })
        }
    }

    suspend fun deleteGroupAtomic(id: String) {
        client.post("${config.restUrl}/rpc/gaga_group_delete") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_group_id", id) })
        }
    }

    suspend fun getGroupMembers(groupId: String): List<GroupMemberRow> =
        client.get("${config.restUrl}/group_members") {
            auth()
            parameter("select", "*")
            parameter("group_id", "eq.$groupId")
        }.body()

    // ---- Advanced group administration (foundation upgrade) ----

    suspend fun transferGroupOwnership(groupId: String, newOwnerId: String) {
        client.post("${config.restUrl}/rpc/gaga_group_transfer_ownership") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_group_id", groupId)
                put("p_new_owner_id", newOwnerId)
            })
        }
    }

    suspend fun createGroupInvite(
        groupId: String,
        expiresInSeconds: Int? = 604800,
        maxUses: Int? = null,
    ): String = client.post("${config.restUrl}/rpc/gaga_group_create_invite") {
        auth()
        contentType(ContentType.Application.Json)
        setBody(buildJsonObject {
            put("p_group_id", groupId)
            expiresInSeconds?.let { put("p_expires_in_seconds", it) }
            maxUses?.let { put("p_max_uses", it) }
        })
    }.body()

    suspend fun revokeGroupInvite(token: String) {
        client.post("${config.restUrl}/rpc/gaga_group_revoke_invite") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_token", token) })
        }
    }

    suspend fun joinGroupByInvite(token: String): String =
        client.post("${config.restUrl}/rpc/gaga_group_join_by_invite") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_token", token) })
        }.body()

    suspend fun requestGroupMembership(groupId: String): String =
        client.post("${config.restUrl}/rpc/gaga_group_request_to_join") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_group_id", groupId) })
        }.body()

    suspend fun reviewGroupJoinRequest(requestId: String, approve: Boolean) {
        client.post("${config.restUrl}/rpc/gaga_group_review_join_request") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_request_id", requestId)
                put("p_approve", approve)
            })
        }
    }

    suspend fun saveGroupCustomRole(
        groupId: String,
        roleKey: String,
        displayName: String,
        permissions: JsonObject,
    ): String = client.post("${config.restUrl}/rpc/gaga_group_create_custom_role") {
        auth()
        contentType(ContentType.Application.Json)
        setBody(buildJsonObject {
            put("p_group_id", groupId)
            put("p_role_key", roleKey)
            put("p_display_name", displayName)
            put("p_permissions", permissions)
        })
    }.body()

    suspend fun assignGroupCustomRole(groupId: String, userId: String, roleKey: String) {
        client.post("${config.restUrl}/rpc/gaga_group_assign_custom_role") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_group_id", groupId)
                put("p_user_id", userId)
                put("p_role_key", roleKey)
            })
        }
    }

    // ---- Notifications ----

    suspend fun getNotifications(userId: String, limit: Int = 50): List<NotificationRow> =
        client.get("${config.restUrl}/notifications") {
            auth()
            parameter("select", "*")
            parameter("user_id", "eq.$userId")
            parameter("order", "created_at.desc,id.desc")
            parameter("limit", limit)
        }.body()

    suspend fun getNotificationsPage(userId: String, offset: Int): List<NotificationRow> =
        client.get("${config.restUrl}/notifications") {
            require(offset >= 0)
            auth(); parameter("select", "*"); parameter("user_id", "eq.$userId")
            parameter("order", "created_at.desc,id.desc"); parameter("limit", 50); parameter("offset", offset)
        }.body()

    suspend fun dismissNotifications(userId: String, ids: List<String>) {
        require(ids.isNotEmpty() && ids.size <= 100)
        require(ids.all { it.matches(Regex("[a-zA-Z0-9-]+")) })
        val removed: List<NotificationRow> = client.delete("${config.restUrl}/notifications") {
            auth(); parameter("user_id", "eq.$userId"); parameter("id", "in.(${ids.distinct().joinToString(",")})")
            header("Prefer", "return=representation")
        }.body()
        check(removed.map { it.id }.toSet() == ids.toSet()) { "Some notifications could not be dismissed" }
    }

    /** Exact unread count across all pages, protected by the caller's RLS. */
    suspend fun getUnreadNotificationCount(userId: String): Int {
        val response = client.head("${config.restUrl}/notifications") {
            auth()
            parameter("select", "id")
            parameter("user_id", "eq.$userId")
            parameter("or", "(read.eq.false,read.is.null)")
            parameter("limit", 1)
            header("Prefer", "count=exact")
        }
        check(response.status.value in 200..299) { "Unread count request failed" }
        val total = response.headers["Content-Range"]?.substringAfterLast('/')?.toIntOrNull()
        check(total != null && total >= 0) { "Unread count unavailable" }
        return total
    }

    suspend fun markNotificationRead(id: String) {
        val rows: List<NotificationRow> = client.patch("${config.restUrl}/notifications") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=representation")
            contentType(ContentType.Application.Json)
            setBody(mapOf("read" to true))
        }.body()
        check(rows.size == 1) { "Notification no longer available" }
    }

    suspend fun markAllNotificationsRead(userId: String) {
        client.patch("${config.restUrl}/notifications") {
            auth()
            parameter("user_id", "eq.$userId")
            parameter("or", "(read.eq.false,read.is.null)")
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(mapOf("read" to true))
        }
    }

    // ---- Shared Chat Message Pins ----

    /** Pins a server-synced message for every participant in the conversation. */
    suspend fun pinChatMessage(chatId: String, messageId: String) {
        client.post("${config.restUrl}/rpc/gaga_pin_message") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_chat_id", chatId)
                put("p_message_id", messageId)
            })
        }
    }

    /** Removes a shared conversation pin. Backend membership checks remain authoritative. */
    suspend fun unpinChatMessage(chatId: String, messageId: String) {
        client.post("${config.restUrl}/rpc/gaga_unpin_message") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject {
                put("p_chat_id", chatId)
                put("p_message_id", messageId)
            })
        }
    }

    /** Returns the current shared pin list, newest pin first. */
    suspend fun getChatPinnedMessages(chatId: String): List<ChatPinnedMessageRow> =
        client.post("${config.restUrl}/rpc/gaga_list_pinned_messages") {
            auth()
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("p_chat_id", chatId) })
        }.body()

    // ---- Saved Messages ----

    suspend fun getSavedMessages(userId: String, limit: Int = 200): List<SavedMessageRow> =
        client.get("${config.restUrl}/saved_messages") {
            auth()
            parameter("select", "*")
            parameter("user_id", "eq.$userId")
            parameter("order", "saved_at.desc")
            parameter("limit", limit)
        }.body()

    suspend fun saveMessage(payload: SavedMessageInsert): SavedMessageRow =
        client.post("${config.restUrl}/saved_messages") {
            auth()
            header("Prefer", "return=representation")
            contentType(ContentType.Application.Json)
            setBody(payload)
        }.body<List<SavedMessageRow>>().single()

    suspend fun deleteSavedMessage(id: String) {
        val rows: List<SavedMessageRow> = client.delete("${config.restUrl}/saved_messages") {
            auth()
            parameter("id", "eq.$id")
            header("Prefer", "return=representation")
        }.body()
        check(rows.size == 1) { "Saved message no longer available" }
    }

    // ---- Typing ----

    suspend fun upsertTyping(chatId: String, userId: String, isTyping: Boolean) {
        client.post("${config.restUrl}/typing") {
            auth()
            parameter("on_conflict", "chat_id,user_id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(
                mapOf(
                    "chat_id" to chatId,
                    "user_id" to userId,
                    "is_typing" to isTyping,
                    "updated_at" to iso(System.currentTimeMillis()),
                ),
            )
        }
    }

    // ---- Account ----

    /** Removes owned Storage files, then deletes the account with recent authentication. */
    suspend fun deleteMyAccount() {
        client.post("${config.functionsUrl}/delete-account-secure") {
            auth()
            header("Prefer", "return=minimal")
            contentType(ContentType.Application.Json)
            setBody(emptyMap<String, String>())
        }
    }

    // ---- Presence ----

    suspend fun upsertPresence(userId: String, isOnline: Boolean) {
        client.post("${config.restUrl}/presence") {
            auth()
            parameter("on_conflict", "user_id")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
            contentType(ContentType.Application.Json)
            setBody(
                mapOf(
                    "user_id" to userId,
                    "is_online" to isOnline,
                    "last_seen" to iso(System.currentTimeMillis()),
                    "updated_at" to iso(System.currentTimeMillis()),
                ),
            )
        }
    }
}


@Serializable
private data class FavoriteFriendRow(
    @SerialName("friend_id") val friendId: String,
)
