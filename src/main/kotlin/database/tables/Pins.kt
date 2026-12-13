package database.tables

import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.javatime.date
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

object Pins : LongIdTable("pin") {
    val userId = reference("user_id", Users)
    val tripId = reference("trip_id", Trips).nullable()
    val title = text("title")
    val description = text("description").nullable()
    val place = text("place").nullable()
    val countryCode = text("country_code").nullable()
    val latitude = double("latitude")
    val longitude = double("longitude")

    // Toujours fournie par l'API (date choisie dans le formulaire, sinon aujourd'hui)
    val pinDate = date("pin_date")

    val visibility = pgEnumeration(
        name = "visibility",
        sqlTypeName = "visibility_type",
        fromDb = { Visibility.fromDb(it as String) },
        toDb = { it.db },
    )
    val favorite = bool("favorite").default(false)
    val createdAt = timestampWithTimeZone("created_at").databaseGenerated()
}
