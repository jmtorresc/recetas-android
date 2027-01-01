package com.jamonete.coquus.data

import com.jamonete.coquus.core.AppJson
import com.jamonete.coquus.core.fold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Las últimas búsquedas, la más reciente primero. Van con la copia local y se borran al salir de la cuenta. */
class SearchHistory(private val cache: CacheDao, private val scope: CoroutineScope) {
    private val mutex = Mutex()

    val all: Flow<List<String>> = cache.watchDocument(NAME).map(::read).distinctUntilChanged()

    fun add(text: String): Job = scope.launch {
        mutex.withLock {
            val others = read(cache.document(NAME)).filter { fold(it) != fold(text) }
            cache.saveDocument(DocumentRow(NAME, AppJson.encodeToString((listOf(text) + others).take(MAX)), etag = null))
        }
    }

    fun forget(): Job = scope.launch { mutex.withLock { cache.deleteDocument(NAME) } }

    private fun read(row: DocumentRow?): List<String> = row?.let { decode<List<String>>(it.data) }.orEmpty()

    private companion object {
        const val NAME = "searches"
        const val MAX = 8
    }
}
