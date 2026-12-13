package database.tables

import io.r2dbc.postgresql.codec.Json
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.Table

/**
 * Colonne `jsonb`, manipulée comme une chaîne JSON déjà sérialisée.
 * Même souci que [PgEnumColumnType] : R2DBC envoie les String en `varchar`, Postgres exige un cast.
 */
class JsonbColumnType : ColumnType<String>() {

    override fun sqlType() = "JSONB"

    // Le driver R2DBC renvoie le jsonb sous forme de io.r2dbc.postgresql.codec.Json.
    override fun valueFromDB(value: Any): String = if (value is Json) value.asString() else value.toString()

    override fun parameterMarker(value: String?) = "?::jsonb"
}

fun Table.jsonb(name: String): Column<String> = registerColumn(name, JsonbColumnType())
