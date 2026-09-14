package com.uroflow.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.uroflow.app.data.model.FlowSample

@Entity(
    tableName = "flow_samples",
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
data class FlowSampleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "studyId")
    val studyId: Long,
    @ColumnInfo(name = "timestamp")
    val timestamp: Long,
    @ColumnInfo(name = "peso_gramos")
    val pesoGramos: Float,
    @ColumnInfo(name = "flujo_ml_s")
    val flujoMlS: Float
)

fun FlowSampleEntity.toModel(): FlowSample = FlowSample(
    id = id,
    studyId = studyId,
    timestamp = timestamp,
    pesoGramos = pesoGramos,
    flujoMlS = flujoMlS
)

fun FlowSample.toEntity(): FlowSampleEntity = FlowSampleEntity(
    id = id,
    studyId = studyId,
    timestamp = timestamp,
    pesoGramos = pesoGramos,
    flujoMlS = flujoMlS
)
