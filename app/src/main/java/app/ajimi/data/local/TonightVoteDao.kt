package app.ajimi.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Les votes pour ce soir (AJI-103). */
@Dao
interface TonightVoteDao {
    /** Les votes de la soirée [evening], des membres encore au carnet. */
    @Query(
        """
        SELECT v.* FROM tonight_vote v JOIN member m ON m.id = v.memberId
        WHERE v.evening = :evening AND v.deletedAt IS NULL AND m.deletedAt IS NULL
        """,
    )
    fun observe(evening: Long): Flow<List<TonightVoteEntity>>

    @Query("SELECT * FROM tonight_vote WHERE id = :id")
    suspend fun get(id: String): TonightVoteEntity?
}
