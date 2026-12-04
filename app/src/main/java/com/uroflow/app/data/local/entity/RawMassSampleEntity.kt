package com.uroflow.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.uroflow.app.data.model.RawMassSample

@Entity(
    tableName = "raw_mass_samples",
    foreignKeys = [
        ForeignKey(
            entity = StudyEntity::class,
            parentColumns = ["id"],
            childColumns = ["studyId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("studyId")]
)
data class RawMassSampleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "studyId")
    val studyId: Long,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
    @ColumnInfo(name = "masa_g")
    val masaG: Float
)

fun RawMassSampleEntity.toModel(): RawMassSample = RawMassSample(
    id = id,
    studyId = studyId,
    timestamp = timestamp,
    masaG = masaG
)

fun RawMassSample.toEntity(): RawMassSampleEntity = RawMassSampleEntity(
    id = id,
    studyId = studyId,
    timestamp = timestamp,
    masaG = masaG
)
