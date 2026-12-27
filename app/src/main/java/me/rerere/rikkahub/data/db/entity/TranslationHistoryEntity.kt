package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 旧版独立翻译页的历史表，用于保留已有数据库中的记录。
 */
@Entity(
    tableName = "translation_history",
    indices = [Index(value = ["create_at"])]
)
data class TranslationHistoryEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("source_text")
    val sourceText: String,
    @ColumnInfo("translated_text")
    val translatedText: String,
    // BCP 47 语言标签
    @ColumnInfo("target_language")
    val targetLanguage: String,
    @ColumnInfo("model_id")
    val modelId: String,
    @ColumnInfo("create_at")
    val createAt: Long,
)
