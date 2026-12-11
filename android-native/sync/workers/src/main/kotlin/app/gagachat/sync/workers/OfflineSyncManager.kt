package app.gagachat.sync.workers

import app.gagachat.core.database.dao.MessageDao
import app.gagachat.sync.outbox.OutboxScheduler
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rehydrates the durable outbox after process death or a long offline period.
 * MessageDao's unique clientMessageId index and the server idempotency key keep
 * repeated scheduling/delivery from creating duplicate messages.
 */
@Singleton
class OfflineSyncManager @Inject constructor(
    private val messageDao: MessageDao,
    private val outboxScheduler: OutboxScheduler,
) {
    suspend fun requeuePendingMessages(): Int {
        val pending = messageDao.getPending()
        pending.forEach { message -> outboxScheduler.enqueueMessageSend(message.clientMessageId) }
        return pending.size
    }

    suspend fun retryFailedMessage(clientMessageId: String): Boolean {
        val message = messageDao.getByClientMessageId(clientMessageId) ?: return false
        if (message.status != "FAILED" || message.serverMessageId != null) return false
        outboxScheduler.enqueueMessageSend(message.clientMessageId)
        return true
    }
}
