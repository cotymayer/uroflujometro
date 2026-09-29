package com.uroflow.app.repository

import com.uroflow.app.data.local.dao.UserDao
import com.uroflow.app.data.local.entity.toEntity
import com.uroflow.app.data.local.entity.toModel
import com.uroflow.app.data.model.User
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class UserRepository(
    private val userDao: UserDao
) {

    suspend fun saveUser(user: User): Long = withContext(Dispatchers.IO) {
        userDao.insert(user.toEntity())
    }

    fun getUserById(id: Long): Flow<User?> = userDao.getUserById(id).map { it?.toModel() }

    fun getAllUsers(): Flow<List<User>> = userDao.getAllUsers().map { list -> list.map { it.toModel() } }

    suspend fun updateUser(user: User) = withContext(Dispatchers.IO) {
        userDao.updateUser(user.toEntity())
    }

    suspend fun deleteUser(user: User) = withContext(Dispatchers.IO) {
        userDao.deleteUser(user.toEntity())
    }
}
