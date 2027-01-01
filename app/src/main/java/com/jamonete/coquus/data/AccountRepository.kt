package com.jamonete.coquus.data

import com.jamonete.coquus.core.Account
import com.jamonete.coquus.core.AppJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Quién ha entrado. */
class AccountRepository(private val api: Api, private val cache: CacheDao) {
    val account: Flow<Account?> =
        cache.watchDocument(ACCOUNT).map { row -> row?.let { decode<Account>(it.data) } }.distinctUntilChanged()

    suspend fun refresh(): Account = api.account().also { save(it) }

    suspend fun save(account: Account) {
        cache.saveDocument(DocumentRow(ACCOUNT, AppJson.encodeToString(account), etag = null))
        cache.saveDocument(DocumentRow(OWNER, AppJson.encodeToString(account.id), etag = null))
    }

    /** De quién es lo que se cambia. Se sabe desde que se entra; si no, se pregunta. */
    suspend fun id(): String {
        val account = cache.document(ACCOUNT)?.let { decode<Account>(it.data) } ?: return refresh().id
        // La versión anterior no lo apuntaba
        if (last() != account.id) save(account)
        return account.id
    }

    /** De quién es lo que queda en el dispositivo por mandar o a medio escribir, también después de cerrarse la sesión. */
    suspend fun last(): String? = cache.document(OWNER)?.let { decode<String>(it.data) }

    private companion object {
        const val ACCOUNT = "account"

        /** Con el prefijo de los borradores, porque se conserva con ellos. */
        const val OWNER = Drafts.PREFIX + "owner"
    }
}
