package github.ponyhuang.gimi.data.conversation.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Index
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Metadata owned by the app for an ADK session. Session events remain in ADK's database.
 *
 * `lastMessage` 是抽屉行的预览文本：ADK 的 `listSessions` 不返回事件，若每行都去读会话
 * 全量历史只为算预览，代价随会话长度线性增长。预览是应用自己的展示数据，因此在这里持久化。
 *
 * `partition` 是会话存储分区（ADK 的 user id）：助手与 Chatbot 共用本库但各占一个分区，
 * 「当前会话」标记（isLast）按分区各自生效，一个分区激活不得清除另一个分区的指针。
 */
@Entity(
    tableName = "conversation_metadata",
    primaryKeys = ["partition", "sessionId"],
    indices = [
        Index(
            value = ["partition", "isLast"],
            name = "index_conversation_metadata_partition_isLast",
        ),
    ],
)
data class ConversationMetadataEntity(
    val partition: String,
    val sessionId: String,
    val model: String = "",
    val isLast: Boolean = false,
    val toolConfigurationJson: String = "",
    val lastMessage: String = "",
)

@Dao
interface ConversationMetadataDao {
    @Query("SELECT * FROM conversation_metadata WHERE partition = :partition")
    suspend fun getAll(partition: String): List<ConversationMetadataEntity>

    @Query("SELECT * FROM conversation_metadata WHERE partition = :partition AND sessionId = :sessionId")
    suspend fun get(partition: String, sessionId: String): ConversationMetadataEntity?

    @Query("SELECT * FROM conversation_metadata WHERE partition = :partition AND isLast = 1 LIMIT 1")
    suspend fun getLast(partition: String): ConversationMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConversationMetadataEntity)

    @Query("UPDATE conversation_metadata SET isLast = 0 WHERE partition = :partition AND isLast = 1")
    suspend fun clearLast(partition: String)

    @Query("DELETE FROM conversation_metadata WHERE partition = :partition AND sessionId = :sessionId")
    suspend fun delete(partition: String, sessionId: String)

    @Query(
        "UPDATE conversation_metadata " +
            "SET toolConfigurationJson = :configurationJson " +
            "WHERE partition = :partition AND sessionId = :sessionId",
    )
    suspend fun setToolConfiguration(partition: String, sessionId: String, configurationJson: String)

    /** 更新抽屉行预览；只改一列，不重写整行。 */
    @Query("UPDATE conversation_metadata SET lastMessage = :lastMessage WHERE partition = :partition AND sessionId = :sessionId")
    suspend fun setLastMessage(partition: String, sessionId: String, lastMessage: String)

    /** Atomically makes [sessionId] the sole current conversation within [partition]. */
    @Transaction
    suspend fun activate(partition: String, sessionId: String, defaultModel: String): ConversationMetadataEntity {
        clearLast(partition)
        val active = get(partition, sessionId)?.copy(isLast = true)
            ?: ConversationMetadataEntity(
                partition = partition,
                sessionId = sessionId,
                model = defaultModel,
                isLast = true,
            )
        upsert(active)
        return active
    }

    /** Updates a session's model while preserving its current-session state. */
    @Transaction
    suspend fun setModel(partition: String, sessionId: String, model: String) {
        val updated = get(partition, sessionId)?.copy(model = model)
            ?: ConversationMetadataEntity(partition = partition, sessionId = sessionId, model = model)
        upsert(updated)
    }
}

/** 一条已上传到厂商文件服务的注册记录；fileId 是厂商侧真源，本地另存归档绑定供打开兜底。 */
@Entity(
    tableName = "uploaded_files",
    primaryKeys = ["vendor", "connectionScope", "fileId"],
)
data class UploadedFileEntity(
    val fileId: String,
    val vendor: String,
    val displayName: String,
    val mimeType: String,
    val bytes: Long,
    val createdAtEpochSeconds: Long,
    val localPath: String? = null,
    val connectionScope: String = "",
)

/** 会话引用的本地文档正文及归档绑定，独立于厂商的远端文件列表。 */
@Entity(tableName = "extracted_documents", primaryKeys = ["vendor", "fileId"])
data class ExtractedDocumentEntity(
    val vendor: String,
    val fileId: String,
    val text: String,
    val localPath: String? = null,
)

@Dao
interface UploadedFileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UploadedFileEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(entities: List<UploadedFileEntity>)

    @Query("SELECT * FROM uploaded_files WHERE vendor = :vendor AND connectionScope = :scope ORDER BY createdAtEpochSeconds DESC")
    fun observeForScope(vendor: String, scope: String): Flow<List<UploadedFileEntity>>

    // 旧会话引用只有 vendor 和 fileId。出现多个连接记录时，不猜测本地归档归属。
    @Query("SELECT CASE WHEN COUNT(localPath) = 1 THEN MAX(localPath) END FROM uploaded_files WHERE fileId = :fileId AND vendor = :vendor")
    suspend fun localPath(fileId: String, vendor: String): String?

    @Query("""
        UPDATE uploaded_files SET localPath = :localPath WHERE fileId = :fileId AND vendor = :vendor
        AND (SELECT COUNT(*) FROM uploaded_files WHERE fileId = :fileId AND vendor = :vendor) = 1
    """)
    suspend fun bindLocalPath(fileId: String, vendor: String, localPath: String)

    @Query("SELECT * FROM extracted_documents WHERE fileId = :fileId AND vendor = :vendor")
    suspend fun extractedDocument(fileId: String, vendor: String): ExtractedDocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun storeExtractedDocument(document: ExtractedDocumentEntity)

    @Query("UPDATE extracted_documents SET localPath = :localPath WHERE fileId = :fileId AND vendor = :vendor")
    suspend fun bindExtractedDocumentPath(fileId: String, vendor: String, localPath: String): Int

    @Query("DELETE FROM uploaded_files WHERE fileId = :fileId AND vendor = :vendor AND connectionScope = :scope")
    suspend fun delete(fileId: String, vendor: String, scope: String)

    @Query("""
        DELETE FROM uploaded_files WHERE fileId = :fileId AND vendor = :vendor
        AND connectionScope = :scope AND createdAtEpochSeconds = :createdAt
    """)
    suspend fun deleteSnapshotEntry(fileId: String, vendor: String, scope: String, createdAt: Long)

    @Transaction
    suspend fun reconcile(additions: List<UploadedFileEntity>, stale: List<UploadedFileEntity>) {
        stale.forEach { deleteSnapshotEntry(it.fileId, it.vendor, it.connectionScope, it.createdAtEpochSeconds) }
        insertNew(additions)
    }
}

@Database(
    entities = [ConversationMetadataEntity::class, UploadedFileEntity::class, ExtractedDocumentEntity::class],
    version = 10,
    exportSchema = false,
)
abstract class ConversationMetadataDatabase : RoomDatabase() {
    abstract fun conversationMetadataDao(): ConversationMetadataDao

    abstract fun uploadedFileDao(): UploadedFileDao
    companion object {
        const val DATABASE_NAME = "conversation-metadata.db"

        /**
         * 7 → 8：为 uploaded_files 增加可空的本地归档绑定列。
         *
         * 非破坏性迁移保留既有会话元数据与已上传文件记录——这些是用户数据，新增一列
         * 没有理由清空整库。列名与 [UploadedFileEntity.localPath] 一致；SQLite 的
         * ADD COLUMN ... TEXT 默认 NULL，与 Kotlin 侧默认值 null 对齐。
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE uploaded_files ADD COLUMN localPath TEXT")
            }
        }

        /**
         * 8 → 9：为 uploaded_files 增加可空的抽取文本列（EXTRACTED_TEXT 模式的内容真源）。
         * 与 7 → 8 同理：新增一列非破坏性，默认 NULL 与 Kotlin 默认值对齐。
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE uploaded_files ADD COLUMN extractedText TEXT")
            }
        }

        /** 旧记录没有连接标识，保留历史归档绑定，等待各连接下次刷新重建列表。 */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE extracted_documents (
                        vendor TEXT NOT NULL, fileId TEXT NOT NULL, text TEXT NOT NULL, localPath TEXT,
                        PRIMARY KEY (vendor, fileId)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO extracted_documents (vendor, fileId, text, localPath)
                    SELECT vendor, fileId, extractedText, localPath FROM uploaded_files WHERE extractedText IS NOT NULL
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE uploaded_files_scoped (
                        fileId TEXT NOT NULL, vendor TEXT NOT NULL, displayName TEXT NOT NULL,
                        mimeType TEXT NOT NULL, bytes INTEGER NOT NULL, createdAtEpochSeconds INTEGER NOT NULL,
                        localPath TEXT, connectionScope TEXT NOT NULL, PRIMARY KEY (vendor, connectionScope, fileId)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO uploaded_files_scoped
                    SELECT fileId, vendor, displayName, mimeType, bytes, createdAtEpochSeconds, localPath, ''
                    FROM uploaded_files WHERE localPath IS NOT NULL AND extractedText IS NULL
                """.trimIndent())
                db.execSQL("DROP TABLE uploaded_files")
                db.execSQL("ALTER TABLE uploaded_files_scoped RENAME TO uploaded_files")
            }
        }
    }
}
