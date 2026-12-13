package features.auth.token

import database.tables.RefreshTokens
import kotlinx.coroutines.flow.singleOrNull
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.or

import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.deleteWhere
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Database access for refresh tokens */

class RefreshTokenRepository(private val database : R2dbcDatabase) {
    suspend fun insert(
        userId: Long,
        tokenHash: String,
        deviceName: String?,
        expiresAt: OffsetDateTime

    ): Long = suspendTransaction(database) {
        val inserted = RefreshTokens.insert {
            it[RefreshTokens.userId] = userId
            it[RefreshTokens.tokenHash] = tokenHash
            it[RefreshTokens.deviceName] = deviceName
            it[RefreshTokens.expiresAt] = expiresAt
        }
        inserted[RefreshTokens.id].value
    }

    suspend fun findByHash(tokenHash: String): RefreshTokenRecord? {
        return suspendTransaction(database) {
            RefreshTokens
                .selectAll()
                .where { RefreshTokens.tokenHash eq tokenHash }
                .singleOrNull()
                ?.toRecord()
        }
    }

    private fun ResultRow.toRecord(): RefreshTokenRecord {
        return RefreshTokenRecord(
            id = this[RefreshTokens.id].value,
            userId = this[RefreshTokens.userId].value,
            deviceName = this[RefreshTokens.deviceName],
            expiresAt = this[RefreshTokens.expiresAt],
            revokedAt = this[RefreshTokens.revokedAt],
        )
    }

    suspend fun revoke(id : Long ): Boolean = suspendTransaction(database) {
        RefreshTokens.update({ (RefreshTokens.id eq id) and (RefreshTokens.revokedAt.isNull())}) {
            it[RefreshTokens.revokedAt] = OffsetDateTime.now(ZoneOffset.UTC)
        } > 0
    }

    suspend fun deleteDeadBefore(cutoff: OffsetDateTime): Int = suspendTransaction(database) {
        RefreshTokens.deleteWhere {
            (RefreshTokens.expiresAt less cutoff) or (RefreshTokens.revokedAt less cutoff)
        }
    }
}
