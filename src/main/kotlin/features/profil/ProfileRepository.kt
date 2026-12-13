package features.profil

import database.tables.Medias
import database.tables.Users
import io.ktor.websocket.ProtocolViolationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.singleOrNull
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.lowerCase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import java.util.UUID

class ProfileRepository (private val database : R2dbcDatabase) {

    suspend fun findByPseudo(pseudo: String): PublicProfileResponse? = suspendTransaction(database) {
        Users
            .selectAll()
            .where { Users.username.lowerCase() eq pseudo.lowercase().trim() }
            .map {
                PublicProfileResponse(
                    name = it[Users.name],
                    pseudo = it[Users.username],
                    surname = it[Users.surname],
                    avatarMediaId = it[Users.avatarMediaId]?.value?.toString(),
                    bannerMediaId = it[Users.bannerMediaId]?.value?.toString()
                )
            }
            .singleOrNull()
    }
    suspend fun findById(id : Long): ProfileResponse? = suspendTransaction(database){
        Users
            .selectAll()
            .where { Users.id eq  id }
            .map {
                ProfileResponse(
                    id = it[Users.id].value,
                    email = it[Users.email],
                    name = it[Users.name],
                    pseudo = it[Users.username],
                    surname = it[Users.surname],
                    homeCity = it[Users.homeCity],
                    avatarMediaId = it[Users.avatarMediaId]?.value?.toString(),
                    bannerMediaId = it[Users.bannerMediaId]?.value?.toString()
                )
            }
            .singleOrNull()
    }

    suspend fun update(
        id: Long,
        name: String? = null,
        email: String? = null,
        surname: String? = null,
        homeCity: String? = null,
        username : String? = null,
        avatarMediaId: UUID? = null,
        bannerMediaId: UUID? = null,
    ): Boolean = suspendTransaction(database) {
        Users.update({ Users.id eq id }) { row ->
            username?.let { row[Users.username] = it }
            email?.let { row[Users.email] = it }
            name?.let { row[Users.name] = it }      //.let update the row if the value is not null
            surname?.let { row[Users.surname] = it }
            homeCity?.let { row[Users.homeCity] = it }
            avatarMediaId?.let { row[Users.avatarMediaId] = EntityID(it, Medias) }
            bannerMediaId?.let { row[Users.bannerMediaId] = EntityID(it, Medias) }
        }>0
    }
}