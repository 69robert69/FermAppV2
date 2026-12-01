package com.fermapp.api

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.Path
import java.security.SecureRandom
import java.util.Base64
import org.springframework.boot.SpringApplication

/**
 * Local development: starts PostgreSQL in apps/api/.tmp/pgdata, then the API with the demo farm.
 * Replaces the Node scripts dev-local.mjs and prepare-local.mjs. Run it from apps/api with
 * `mvnw spring-boot:test-run -Dspring-boot.run.main-class=com.fermapp.api.DevLocalKt`
 * (Start-FermApp.bat does this). The database keeps its data between runs, and a database
 * created by the old Node script (PostgreSQL 18, user fermapp) is taken over as it is.
 * A second instance can use other folders and ports: -Ddevlocal.dataDir, -Ddevlocal.port and
 * the Spring argument --server.port.
 */
private val PORT = System.getProperty("devlocal.port")?.toInt() ?: 54320
private const val USER = "fermapp"
private const val PASSWORD = "fermapp"
private const val DATABASE = "fermapp"

fun main(args: Array<String>) {
    val apiRoot = Path.of("").toAbsolutePath()
    prepareEnvFile(apiRoot)

    val dataDir = System.getProperty("devlocal.dataDir")?.let { Path.of(it) } ?: apiRoot.resolve(".tmp").resolve("pgdata")
    val firstRun = !Files.exists(dataDir.resolve("PG_VERSION"))
    val builder = EmbeddedPostgres.builder()
        .setDataDirectory(dataDir)
        .setCleanDataDirectory(false)
        .setPort(PORT)
        .setLocaleConfig("locale", "C")
        .setLocaleConfig("encoding", "UTF8")
    // An existing cluster may have no "postgres" role (the Node script made fermapp the superuser),
    // so the readiness check signs in as fermapp. A new cluster gets that role right after start.
    if (!firstRun) builder.setConnectConfig("user", USER).setConnectConfig("password", PASSWORD)

    println("Starting the database...")
    val postgres = builder.start()
    if (firstRun) {
        postgres.postgresDatabase.connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("CREATE ROLE $USER LOGIN SUPERUSER PASSWORD '$PASSWORD'")
                statement.execute("CREATE DATABASE $DATABASE OWNER $USER")
            }
        }
    }
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { postgres.close() } })

    // System properties take precedence over apps/api/.env.
    System.setProperty("DATABASE_URL", "postgresql://$USER:$PASSWORD@localhost:$PORT/$DATABASE")
    System.setProperty("SEED_DEMO_DATA", "true")

    val serverPort = args.firstOrNull { it.startsWith("--server.port=") }?.substringAfter('=') ?: System.getenv("PORT") ?: "4000"
    println("Starting the server. Phones on this network reach it at http://${lanAddress()}:$serverPort")
    SpringApplication.run(FermAppApplication::class.java, *args)
}

/** Creates apps/api/.env from the example on the first run, with a local database and a random token secret. */
private fun prepareEnvFile(apiRoot: Path) {
    val env = apiRoot.resolve(".env")
    if (Files.exists(env)) return
    val secret = ByteArray(48).also { SecureRandom().nextBytes(it) }
    val content = Files.readString(apiRoot.resolve(".env.example"))
        .replace(Regex("(?m)^DATABASE_URL=.*$"), "DATABASE_URL=postgresql://$USER:$PASSWORD@localhost:$PORT/$DATABASE")
        .replace(Regex("(?m)^REDIS_URL=.*$"), "REDIS_URL=")
        .replace(Regex("(?m)^JWT_ACCESS_SECRET=.*$"), "JWT_ACCESS_SECRET=" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret))
    Files.writeString(env, content)
}

private val VIRTUAL = Regex("vethernet|virtualbox|vmware|wsl|hyper-v|loopback|bluetooth|tailscale|zerotier", RegexOption.IGNORE_CASE)

/** The computer's address on the local network, preferring home networks (192.168.x.x). */
private fun lanAddress(): String {
    val candidates = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !VIRTUAL.containsMatchIn(it.displayName ?: it.name) }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .map { it.hostAddress }
    return candidates.firstOrNull { it.startsWith("192.168.") } ?: candidates.firstOrNull { it.startsWith("10.") } ?: candidates.firstOrNull() ?: "127.0.0.1"
}
