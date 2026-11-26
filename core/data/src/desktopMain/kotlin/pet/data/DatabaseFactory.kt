package pet.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import pet.data.db.PetDatabase
import java.util.Properties

/** [path] is a database file, or empty for an in-memory database. */
fun openDatabase(path: String): PetDatabase =
    PetDatabase(JdbcSqliteDriver("jdbc:sqlite:$path", Properties(), PetDatabase.Schema))
