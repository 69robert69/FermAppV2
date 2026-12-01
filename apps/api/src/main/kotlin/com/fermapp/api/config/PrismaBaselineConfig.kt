package com.fermapp.api.config

import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource
import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Takes over a database created by the TypeScript server. The Flyway scripts V1..V5 are the
 * Prisma migrations, in order; when the database has a `_prisma_migrations` table and no
 * Flyway history yet, it is baselined at the last Prisma migration that was applied, so the
 * remaining ones run normally.
 */
@Configuration
class PrismaBaselineConfig {

    @Bean
    fun prismaAwareMigration(dataSource: DataSource): FlywayMigrationStrategy = FlywayMigrationStrategy { flyway ->
        val applied = appliedPrismaMigrations(dataSource)
        if (applied > 0) {
            log.info("Prisma database found: baselining at version {} of {}", applied, PRISMA_MIGRATIONS.size)
            Flyway.configure()
                .configuration(flyway.configuration)
                .baselineOnMigrate(true)
                .baselineVersion(applied.toString())
                .baselineDescription("Prisma migrations")
                .load()
                .migrate()
        } else {
            flyway.migrate()
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(PrismaBaselineConfig::class.java)

        /** The Prisma migration folders, in the order of the Flyway versions 1..n. */
        val PRISMA_MIGRATIONS = listOf(
            "20261118000000_init",
            "20261119000000_parcel_intelligence",
            "20261120000000_map_and_parcel_plan",
            "20261121000000_tillage_systems",
            "20261122000000_euro_economics",
        )

        private fun tableExists(connection: Connection, table: String): Boolean =
            connection.metaData.getTables(null, null, table, arrayOf("TABLE")).use { it.next() }

        /**
         * The number of leading Prisma migrations that finished, or 0 when this is not a Prisma
         * database or Flyway already manages it.
         */
        fun appliedPrismaMigrations(dataSource: DataSource): Int =
            try {
                dataSource.connection.use { connection ->
                    if (tableExists(connection, "flyway_schema_history") || !tableExists(connection, "_prisma_migrations")) {
                        return 0
                    }
                    val finished = HashSet<String>()
                    connection.createStatement().use { statement ->
                        statement.executeQuery(
                            "SELECT migration_name FROM \"_prisma_migrations\" WHERE finished_at IS NOT NULL AND rolled_back_at IS NULL",
                        ).use { rows ->
                            while (rows.next()) {
                                finished.add(rows.getString(1))
                            }
                        }
                    }
                    PRISMA_MIGRATIONS.takeWhile { it in finished }.size
                }
            } catch (error: SQLException) {
                log.warn("Could not read the Prisma migration history: {}", error.message)
                0
            }
    }
}
