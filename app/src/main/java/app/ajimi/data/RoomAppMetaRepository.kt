package app.ajimi.data

import app.ajimi.data.local.AppMetaDao
import app.ajimi.data.local.AppMetaEntity
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

class RoomAppMetaRepository @Inject constructor(
    private val dao: AppMetaDao,
) : AppMetaRepository {

    override fun observe(key: MetaKey): Flow<String?> = dao.observe(key.storageKey).distinctUntilChanged()

    override suspend fun set(key: MetaKey, value: String?) {
        if (value == null) dao.delete(key.storageKey) else dao.upsert(AppMetaEntity(key.storageKey, value))
    }
}
