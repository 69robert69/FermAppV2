package ro.fermapp.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Agriculture
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import ro.fermapp.app.presentation.screens.AssistantScreen
import ro.fermapp.app.presentation.screens.CalendarScreen
import ro.fermapp.app.presentation.screens.CatalogDetailScreen
import ro.fermapp.app.presentation.screens.CatalogEditorScreen
import ro.fermapp.app.presentation.screens.CatalogScreen
import ro.fermapp.app.presentation.screens.DashboardScreen
import ro.fermapp.app.presentation.screens.EconomicSettingsScreen
import ro.fermapp.app.presentation.screens.FinancialDashboardScreen
import ro.fermapp.app.presentation.screens.IrrigationScreen
import ro.fermapp.app.presentation.screens.MachinesScreen
import ro.fermapp.app.presentation.screens.MapScreen
import ro.fermapp.app.presentation.screens.ParcelDetailScreen
import ro.fermapp.app.presentation.screens.ParcelEditorScreen
import ro.fermapp.app.presentation.screens.ParcelWizardScreen
import ro.fermapp.app.presentation.screens.ReportsScreen
import ro.fermapp.app.presentation.screens.SatelliteScreen
import ro.fermapp.app.presentation.screens.SettingsScreen
import ro.fermapp.app.presentation.screens.TasksScreen
import ro.fermapp.app.presentation.screens.TillageAnalysisScreen
import ro.fermapp.app.presentation.screens.WorkScreen
import ro.fermapp.app.presentation.theme.FarmColors

private data class TabItem(val label: String, val icon: ImageVector)

private val TABS = listOf(
    TabItem("Dashboard", Icons.Outlined.Dashboard),
    TabItem("Map", Icons.Outlined.Map),
    TabItem("Work", Icons.Outlined.Agriculture),
    TabItem("To Do", Icons.Outlined.TaskAlt),
    TabItem("Calendar", Icons.Outlined.CalendarMonth),
    TabItem("Irrigation", Icons.Outlined.WaterDrop),
    TabItem("Reports", Icons.Outlined.Assessment),
    TabItem("AI", Icons.Outlined.Spa),
)

/** The signed-in app: the tabs and every stack screen above them. */
@Composable
fun AppNavHost(controller: NavHostController, navigator: Navigator, tab: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    NavHost(controller, startDestination = Routes.Tabs, modifier = modifier) {
        composable<Routes.Tabs> { Tabs(tab, onTab, navigator) }
        composable<Routes.ParcelDetail> { entry ->
            val route = entry.toRoute<Routes.ParcelDetail>()
            Stacked(route.name, navigator) { ParcelDetailScreen(route.parcelId, navigator) }
        }
        composable<Routes.ParcelEditor> { entry ->
            Stacked("Parcel", navigator) { ParcelEditorScreen(entry.toRoute<Routes.ParcelEditor>().parcelId, navigator) }
        }
        composable<Routes.ParcelWizard> { entry ->
            val route = entry.toRoute<Routes.ParcelWizard>()
            Stacked("Parcel setup", navigator) { ParcelWizardScreen(route.parcelId, route.draftJson, navigator) }
        }
        composable<Routes.Machines> { Stacked("Machines", navigator) { MachinesScreen(navigator) } }
        composable<Routes.Settings> { Stacked("Settings", navigator) { SettingsScreen(navigator) } }
        composable<Routes.Catalog> { Stacked("Farm catalog", navigator) { CatalogScreen(navigator) } }
        composable<Routes.CatalogDetail> { entry ->
            val route = entry.toRoute<Routes.CatalogDetail>()
            Stacked("Product sheet", navigator) { CatalogDetailScreen(route.kind, route.id, navigator) }
        }
        composable<Routes.CatalogEditor> { entry ->
            val route = entry.toRoute<Routes.CatalogEditor>()
            Stacked("Edit catalog", navigator) { CatalogEditorScreen(route.kind, route.id, navigator) }
        }
        composable<Routes.TillageAnalysis> { Stacked("Tillage analysis", navigator) { TillageAnalysisScreen(navigator) } }
        composable<Routes.FinancialDashboard> { Stacked("Financial dashboard", navigator) { FinancialDashboardScreen(navigator) } }
        composable<Routes.EconomicSettings> { Stacked("Costs of diesel, labour and machines", navigator) { EconomicSettingsScreen(navigator) } }
        composable<Routes.SatelliteMonitoring> { entry ->
            val route = entry.toRoute<Routes.SatelliteMonitoring>()
            Stacked("Satellite · ${route.name}", navigator) { SatelliteScreen(route.parcelId, route.name, navigator) }
        }
    }
}

@Composable
private fun Tabs(tab: Int, onTab: (Int) -> Unit, navigator: Navigator) {
    Scaffold(
        containerColor = FarmColors.loam,
        bottomBar = {
            NavigationBar(containerColor = FarmColors.furrow) {
                TABS.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { onTab(index) },
                        icon = { Icon(item.icon, contentDescription = if (item.label == "AI") "AI Assistant" else item.label) },
                        label = { Text(item.label, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = FarmColors.wheat,
                            selectedTextColor = FarmColors.wheat,
                            unselectedIconColor = FarmColors.straw,
                            unselectedTextColor = FarmColors.straw,
                            indicatorColor = FarmColors.ridge,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        val request = navigator.request
        Box(Modifier.padding(padding)) {
            when (tab) {
                Tab.DASHBOARD -> DashboardScreen(navigator)
                Tab.MAP -> MapScreen(navigator)
                // A new request re-creates the screen, so its form starts from the preselection.
                Tab.WORK -> key(request?.token) { WorkScreen(navigator, request?.parcelId, request?.machineId, request?.type) }
                Tab.TODO -> key(request?.token) { TasksScreen(navigator, request?.parcelId) }
                Tab.CALENDAR -> CalendarScreen(navigator)
                Tab.IRRIGATION -> key(request?.token) { IrrigationScreen(navigator, request?.parcelId) }
                Tab.REPORTS -> ReportsScreen(navigator)
                else -> AssistantScreen(navigator)
            }
        }
    }
}

/** A stack screen with the furrow-coloured header and a back arrow. */
@Composable
private fun Stacked(title: String, navigator: Navigator, content: @Composable () -> Unit) {
    Scaffold(
        containerColor = FarmColors.loam,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FarmColors.furrow, titleContentColor = FarmColors.chaff, navigationIconContentColor = FarmColors.chaff),
            )
        },
    ) { padding -> Box(Modifier.padding(padding)) { content() } }
}
