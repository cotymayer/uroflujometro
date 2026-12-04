package com.uroflow.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.uroflow.app.data.model.Clasificacion
import com.uroflow.app.data.model.Study

@Entity(
    tableName = "studies",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("userId")]
)
data class StudyEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "userId")
    val userId: Long,
    @ColumnInfo(name = "fecha_hora")
    val fechaHora: Long,
    @ColumnInfo(name = "qmax")
    val qmax: Float,
    @ColumnInfo(name = "qavg")
    val qavg: Float,
    @ColumnInfo(name = "tvoid")
    val tvoid: Float,
    @ColumnInfo(name = "tqmax")
    val tqmax: Float,
    @ColumnInfo(name = "volumen_total")
    val volumenTotal: Float,
    @ColumnInfo(name = "qr")
    val qr: Float,
    @ColumnInfo(name = "clasificacion")
    val clasificacion: String,
    @ColumnInfo(name = "notas")
    val notas: String?,
    @ColumnInfo(name = "t_flujo", defaultValue = "0")
    val tFlujo: Float = 0f
)

fun StudyEntity.toModel(): Study = Study(
    id = id,
    userId = userId,
    fechaHora = fechaHora,
    qmax = qmax,
    qavg = qavg,
    tvoid = tvoid,
    tqmax = tqmax,
    volumenTotal = volumenTotal,
    qr = qr,
    clasificacion = Clasificacion.valueOf(clasificacion),
    notas = notas,
    tFlujo = tFlujo
)

fun Study.toEntity(): StudyEntity = StudyEntity(
    id = id,
    userId = userId,
    fechaHora = fechaHora,
    qmax = qmax,
    qavg = qavg,
    tvoid = tvoid,
    tqmax = tqmax,
    volumenTotal = volumenTotal,
    qr = qr,
    clasificacion = clasificacion.name,
    notas = notas,
    tFlujo = tFlujo
)
