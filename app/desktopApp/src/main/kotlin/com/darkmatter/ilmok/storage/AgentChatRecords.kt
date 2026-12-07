package com.darkmatter.ilmok.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.darkmatter.ilmok.application.AgentChatExchange
import com.darkmatter.ilmok.application.AgentChatFolder
import com.darkmatter.ilmok.application.AgentChatReply
import com.darkmatter.ilmok.application.AgentChatSession
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.ReviewAgent
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

@Entity
data class AgentChatFolderRow(@PrimaryKey val id: String, val name: String) {
    fun folder() = AgentChatFolder(id, name)
}

@Entity(
    foreignKeys = [ForeignKey(entity = AgentChatFolderRow::class, parentColumns = ["id"], childColumns = ["folderId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index("folderId")],
)
data class AgentChatSessionRow(@PrimaryKey val id: String, val folderId: String, val title: String) {
    fun session() = AgentChatSession(id, folderId, title)
}

@Entity(
    foreignKeys = [ForeignKey(entity = AgentChatSessionRow::class, parentColumns = ["id"], childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE)],
    indices = [Index("id", unique = true), Index("sessionId", "sequence")],
)
data class AgentChatTurnRow(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val id: String,
    val sessionId: String,
    val question: String,
)

@Entity(
    primaryKeys = ["turnId", "agent"],
    foreignKeys = [ForeignKey(entity = AgentChatTurnRow::class, parentColumns = ["id"], childColumns = ["turnId"],
        onDelete = ForeignKey.CASCADE)],
)
data class AgentChatReplyRow(
    val turnId: String,
    val agent: String,
    val historySequences: String,
    val answer: String? = null,
    val failure: String? = null,
)

data class AgentChatTurnReplyRow(val turnId: String, val question: String, val agent: String, val answer: String?, val failure: String?) {
    fun reply(): AgentChatReply = when {
        answer != null -> AgentChatReply.Answer(answer)
        failure != null -> AgentChatReply.Error(Failure.valueOf(failure))
        else -> AgentChatReply.Pending
    }
}

data class AgentChatWork(val turn: AgentChatTurnRow, val agent: ReviewAgent, val historySequences: List<Long>)

@Dao
abstract class AgentChatRecords {
    @Query("SELECT * FROM AgentChatFolderRow ORDER BY name COLLATE NOCASE, id")
    abstract fun folders(): Flow<List<AgentChatFolderRow>>

    @Query("SELECT * FROM AgentChatSessionRow WHERE folderId=:folderId ORDER BY title COLLATE NOCASE, id")
    abstract fun sessions(folderId: String): Flow<List<AgentChatSessionRow>>

    @Query("""SELECT t.id AS turnId,t.question,r.agent,r.answer,r.failure
        FROM AgentChatTurnRow t JOIN AgentChatReplyRow r ON r.turnId=t.id
        WHERE t.sessionId=:sessionId ORDER BY t.sequence,r.agent""")
    abstract fun turns(sessionId: String): Flow<List<AgentChatTurnReplyRow>>

    @Insert
    abstract suspend fun insert(folder: AgentChatFolderRow)

    @Insert
    abstract suspend fun insert(session: AgentChatSessionRow)

    @Query("UPDATE AgentChatFolderRow SET name=:name WHERE id=:id")
    abstract suspend fun renameFolder(id: String, name: String): Int

    @Query("UPDATE AgentChatSessionRow SET title=:title WHERE id=:id")
    abstract suspend fun renameSession(id: String, title: String): Int

    @Insert
    protected abstract suspend fun insert(turn: AgentChatTurnRow)

    @Insert
    protected abstract suspend fun insert(replies: List<AgentChatReplyRow>)

    @Query("""SELECT t.sequence FROM AgentChatTurnRow t JOIN AgentChatReplyRow r ON r.turnId=t.id
        WHERE t.sessionId=:sessionId AND r.agent=:agent AND r.answer IS NOT NULL ORDER BY t.sequence""")
    protected abstract suspend fun successfulTurns(sessionId: String, agent: String): List<Long>

    @Query("""SELECT EXISTS(SELECT 1 FROM AgentChatTurnRow t JOIN AgentChatReplyRow r ON r.turnId=t.id
        WHERE t.sessionId=:sessionId AND r.answer IS NULL AND r.failure IS NULL)""")
    protected abstract suspend fun hasPendingReplies(sessionId: String): Boolean

    @Query("""SELECT t.question,r.answer FROM AgentChatTurnRow t JOIN AgentChatReplyRow r ON r.turnId=t.id
        WHERE t.sessionId=:sessionId AND r.agent=:agent AND r.answer IS NOT NULL AND t.sequence IN (:sequences)
        ORDER BY t.sequence""")
    protected abstract suspend fun exchanges(sessionId: String, agent: String, sequences: List<Long>): List<AgentChatExchange>

    @Query("SELECT * FROM AgentChatTurnRow WHERE id=:turnId")
    protected abstract suspend fun turn(turnId: String): AgentChatTurnRow?

    @Query("SELECT historySequences FROM AgentChatReplyRow WHERE turnId=:turnId AND agent=:agent")
    protected abstract suspend fun savedHistory(turnId: String, agent: String): String

    @Query("""UPDATE AgentChatReplyRow SET failure=NULL
        WHERE turnId=:turnId AND agent=:agent AND answer IS NULL AND failure IS NOT NULL""")
    protected abstract suspend fun requeue(turnId: String, agent: String): Int

    @Query("""UPDATE AgentChatReplyRow SET answer=:answer,failure=:failure
        WHERE turnId=:turnId AND agent=:agent AND answer IS NULL AND failure IS NULL""")
    abstract suspend fun finish(turnId: String, agent: String, answer: String?, failure: String?)

    @Query("UPDATE AgentChatReplyRow SET failure=:failure WHERE answer IS NULL AND failure IS NULL")
    abstract suspend fun recover(failure: String)

    @Transaction
    open suspend fun enqueue(turn: AgentChatTurnRow, agents: List<ReviewAgent>): List<AgentChatWork> {
        if (hasPendingReplies(turn.sessionId)) throw AppFailure(Failure.AgentChatBusy)
        val work = agents.map { agent -> AgentChatWork(turn, agent, successfulTurns(turn.sessionId, agent.name)) }
        insert(turn)
        insert(work.map { AgentChatReplyRow(turn.id, it.agent.name, Json.encodeToString(it.historySequences)) })
        return work
    }

    @Transaction
    open suspend fun retry(turnId: String, agent: ReviewAgent): AgentChatWork? {
        if (requeue(turnId, agent.name) == 0) return null
        val turn = turn(turnId) ?: throw AppFailure(Failure.Operation)
        return AgentChatWork(turn, agent, Json.decodeFromString(savedHistory(turnId, agent.name)))
    }

    suspend fun history(work: AgentChatWork): List<AgentChatExchange> =
        work.historySequences.chunked(400).flatMap { exchanges(work.turn.sessionId, work.agent.name, it) }
}
