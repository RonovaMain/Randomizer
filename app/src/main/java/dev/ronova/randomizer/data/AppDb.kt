package dev.ronova.randomizer.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ListEntity::class, ElementEntity::class, StageEntity::class,
        CategoryEntity::class, RuleEntity::class, HistoryEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        /** v1 -> v2: бывшие «профили» (пресеты) стали «категориями». Данные не меняются. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `profiles` RENAME TO `categories`")
            }
        }

        fun create(ctx: Context, fileName: String): AppDb =
            Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, fileName)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
