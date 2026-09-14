package com.uroflow.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.uroflow.app.data.model.Sexo
import com.uroflow.app.data.model.User

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "nombre")
    val nombre: String,
    @ColumnInfo(name = "apellido")
    val apellido: String,
    @ColumnInfo(name = "fecha_nacimiento")
    val fechaNacimiento: Long,
    @ColumnInfo(name = "sexo")
    val sexo: String,
    @ColumnInfo(name = "email_profesional")
    val emailProfesional: String?,
    @ColumnInfo(name = "nombre_profesional")
    val nombreProfesional: String?
)

fun UserEntity.toModel(): User = User(
    id = id,
    nombre = nombre,
    apellido = apellido,
    fechaNacimiento = fechaNacimiento,
    sexo = Sexo.valueOf(sexo),
    emailProfesional = emailProfesional,
    nombreProfesional = nombreProfesional
)

fun User.toEntity(): UserEntity = UserEntity(
    id = id,
    nombre = nombre,
    apellido = apellido,
    fechaNacimiento = fechaNacimiento,
    sexo = sexo.name,
    emailProfesional = emailProfesional,
    nombreProfesional = nombreProfesional
)
