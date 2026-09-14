package com.uroflow.app.data.model

data class User(
    val id: Long,
    val nombre: String,
    val apellido: String,
    val fechaNacimiento: Long,
    val sexo: Sexo,
    val emailProfesional: String?,
    val nombreProfesional: String?
)

enum class Sexo {
    FEMENINO,
    MASCULINO
}
