package database.tables

import io.r2dbc.postgresql.codec.Json
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.ColumnType
import org.jetbrains.exposed.v1.core.Table

/** Jsonb column kept as a JSON string, with a cast because R2DBC sends varchar */

class JsonbColumnType : ColumnType<String>() {
    override fun sqlType() = "JSONB"
    override fun valueFromDB(value: Any): String = if (value is Json) value.asString() else value.toString()
    override fun parameterMarker(value: String?) = "?::jsonb"
}

fun Table.jsonb(name: String): Column<String> = registerColumn(name, JsonbColumnType())
