package ro.fermapp.app.di

import ro.fermapp.app.data.Api
import ro.fermapp.app.data.Auth
import ro.fermapp.app.data.Queries
import ro.fermapp.app.data.Realtime
import ro.fermapp.app.data.Sync
import ro.fermapp.app.data.copilot.CopilotRepository
import ro.fermapp.app.data.copilot.CopilotStore
import ro.fermapp.app.presentation.copilot.CopilotViewModel

/**
 * Where the app's services are wired together: manual dependency injection, which works the same
 * on Android and iOS (Hilt is Android-only). The data layer's services are single instances;
 * ViewModels get theirs from here.
 */
object AppContainer {
    /** Core data reaches the phone even if the user does not open every screen. */
    private val OFFLINE_QUERIES = listOf(
        "dashboard" to "/dashboard",
        "parcels" to "/parcels",
        "work" to "/work",
        "tasks" to "/tasks",
        "irrigation" to "/irrigation",
        "machines" to "/machines",
        "team" to "/team",
    )

    /** Restores the saved session and starts the outbox sender and the live updates. */
    suspend fun startSession() {
        Auth.restore()
        Sync.start()
        Realtime.start()
    }

    /** Fills the offline store after sign-in, then sends what waited in the outbox. */
    suspend fun warmOfflineData() {
        for ((key, path) in OFFLINE_QUERIES) runCatching { Queries.prefetch(key) { Api.getJson(path) } }
        Sync.flush()
    }

    fun copilotViewModel(): CopilotViewModel = CopilotViewModel(CopilotRepository, CopilotStore)
}
