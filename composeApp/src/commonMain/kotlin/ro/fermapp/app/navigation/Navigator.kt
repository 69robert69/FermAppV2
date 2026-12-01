package ro.fermapp.app.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import kotlinx.serialization.Serializable

/** The stack screens above the tabs, as type-safe routes. */
object Routes {
    @Serializable object Tabs
    @Serializable data class ParcelDetail(val parcelId: String, val name: String)
    @Serializable data class ParcelEditor(val parcelId: String? = null)
    @Serializable data class ParcelWizard(val parcelId: String? = null, val draftJson: String? = null)
    @Serializable object Machines
    @Serializable object Settings
    @Serializable object Catalog
    @Serializable data class CatalogDetail(val kind: String, val id: String)
    @Serializable data class CatalogEditor(val kind: String, val id: String? = null)
    @Serializable object TillageAnalysis
    @Serializable object FinancialDashboard
    @Serializable object EconomicSettings
    @Serializable data class SatelliteMonitoring(val parcelId: String, val name: String)
}

/** The bottom tabs, by position. */
object Tab {
    const val DASHBOARD = 0
    const val MAP = 1
    const val WORK = 2
    const val TODO = 3
    const val CALENDAR = 4
    const val IRRIGATION = 5
    const val REPORTS = 6
    const val AI = 7
}

/** What a tab opens with: a preselected parcel, machine or operation type. */
data class TabRequest(val parcelId: String? = null, val machineId: String? = null, val type: String? = null, val token: Long = 0)

/** What screens use to move around, instead of passing the NavController everywhere. */
class Navigator(private val controller: NavHostController, val selectTab: (Int) -> Unit) {
    /** The preselection of the tab opened last with [openTab]; tabs opened otherwise start empty. */
    var request by mutableStateOf<TabRequest?>(null)
        private set
    private var tokens = 0L

    fun open(route: Any) = controller.navigate(route)
    fun back() = controller.popBackStack()

    /** Opens a tab with a preselected parcel, machine or operation type. */
    fun openTab(index: Int, parcelId: String? = null, machineId: String? = null, type: String? = null) {
        tokens += 1
        request = TabRequest(parcelId, machineId, type, tokens)
        controller.popBackStack(Routes.Tabs, inclusive = false)
        selectTab(index)
    }
}
