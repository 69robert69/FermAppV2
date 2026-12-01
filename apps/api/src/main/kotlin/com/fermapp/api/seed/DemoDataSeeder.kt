package com.fermapp.api.seed

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.common.util.Times
import com.fermapp.api.config.AppProperties
import com.fermapp.api.domain.geo.Geo
import com.fermapp.api.domain.geo.Geo.Polygon
import com.fermapp.api.domain.geo.Geo.Position
import com.fermapp.api.domain.model.CropCode
import com.fermapp.api.domain.model.MachineType
import com.fermapp.api.domain.model.Role
import com.fermapp.api.domain.model.TaskPriority
import com.fermapp.api.domain.model.TaskType
import com.fermapp.api.persistence.entity.CropSeason
import com.fermapp.api.persistence.entity.Farm
import com.fermapp.api.persistence.entity.FarmMembership
import com.fermapp.api.persistence.entity.Machine
import com.fermapp.api.persistence.entity.Parcel
import com.fermapp.api.persistence.entity.Task
import com.fermapp.api.persistence.entity.UserAccount
import com.fermapp.api.persistence.repository.CropSeasonRepository
import com.fermapp.api.persistence.repository.FarmMembershipRepository
import com.fermapp.api.persistence.repository.FarmRepository
import com.fermapp.api.persistence.repository.MachineRepository
import com.fermapp.api.persistence.repository.ParcelRepository
import com.fermapp.api.persistence.repository.TaskRepository
import com.fermapp.api.persistence.repository.UserAccountRepository
import com.fermapp.api.security.PasswordHasher
import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Demo data for local development (prisma/seed.ts). It runs when SEED_DEMO_DATA=true, never in
 * production, and only once: an existing demo account means the data is already there.
 */
@Component
class DemoDataSeeder(
    private val properties: AppProperties,
    private val users: UserAccountRepository,
    private val farms: FarmRepository,
    private val memberships: FarmMembershipRepository,
    private val parcels: ParcelRepository,
    private val seasons: CropSeasonRepository,
    private val machines: MachineRepository,
    private val tasks: TaskRepository,
    private val passwords: PasswordHasher,
    private val mapper: ObjectMapper,
) : ApplicationRunner {

    private class DemoParcel(val name: String, val code: String, val geometry: Polygon, val history: Map<Int, CropCode>)

    @Transactional
    override fun run(args: ApplicationArguments) {
        if (!properties.seedDemoData) {
            return
        }
        check(!properties.isProduction) { "Demo data is not loaded in production." }
        if (users.existsByEmail(DEMO_EMAIL)) {
            log.info("Demo data already exists.")
            return
        }

        val farm = Farm()
        farm.name = "Demo Farm"
        farm.county = "Ilfov"
        farms.save(farm)

        val admin = UserAccount()
        admin.email = DEMO_EMAIL
        admin.fullName = "Demo Administrator"
        admin.passwordHash = passwords.hash(DEMO_PASSWORD)
        users.save(admin)

        val membership = FarmMembership()
        membership.farmId = farm.id
        membership.userId = admin.id
        membership.role = Role.ADMIN
        memberships.save(membership)

        val demo = listOf(
            DemoParcel(
                "North 3", "NV-003", rectangle(26.1, 44.8, 0.012, 0.008),
                mapOf(2026 to CropCode.WHEAT, 2025 to CropCode.CORN, 2024 to CropCode.SUNFLOWER, 2023 to CropCode.WHEAT, 2022 to CropCode.SOY),
            ),
            DemoParcel(
                "South-1", "SD-001", rectangle(26.12, 44.78, 0.01, 0.006),
                mapOf(2026 to CropCode.CORN, 2025 to CropCode.SOY, 2024 to CropCode.WHEAT, 2023 to CropCode.RAPESEED),
            ),
            DemoParcel(
                "Lunca Mare", "LM-010", rectangle(26.08, 44.77, 0.016, 0.01),
                mapOf(2025 to CropCode.ALFALFA, 2024 to CropCode.ALFALFA, 2023 to CropCode.ALFALFA),
            ),
        )
        for (item in demo) {
            val metrics = Geo.computeGeoMetrics(item.geometry)
            val parcel = Parcel()
            parcel.farmId = farm.id
            parcel.name = item.name
            parcel.code = item.code
            parcel.county = "Ilfov"
            parcel.geometry = mapper.valueToTree<JsonNode>(item.geometry)
            parcel.areaHa = metrics.areaHa
            parcel.perimeterM = metrics.perimeterM
            parcel.centerLat = metrics.center.lat
            parcel.centerLng = metrics.center.lng
            parcels.save(parcel)
            item.history.forEach { (year, crop) ->
                val season = CropSeason()
                season.parcelId = parcel.id
                season.year = year
                season.crop = crop
                seasons.save(season)
            }
        }

        machines.saveAll(
            listOf(
                machine(farm, "Fendt 724", MachineType.TRACTOR, "Fendt", "724 Vario", 240.0, 22.0, admin),
                machine(farm, "Claas Lexion", MachineType.COMBINE, "Claas", "Lexion 760", 490.0, 45.0, null),
                machine(farm, "John Deere R4040", MachineType.SPRAYER, "John Deere", "R4040i", 310.0, 18.0, null),
            ),
        )

        val task = Task()
        task.farmId = farm.id
        task.type = TaskType.PEST_CHECK
        task.title = "Pest check"
        task.priority = TaskPriority.HIGH
        task.dueDate = Times.now().plusMillis(2 * Times.DAY_MS)
        task.assigneeId = admin.id
        tasks.save(task)

        log.info("Demo account: {} / {}", DEMO_EMAIL, DEMO_PASSWORD)
    }

    private companion object {
        val log = LoggerFactory.getLogger(DemoDataSeeder::class.java)
        const val DEMO_EMAIL = "demo@fermapp.local"
        const val DEMO_PASSWORD = "FermApp-demo-2026"

        fun rectangle(lng: Double, lat: Double, width: Double, height: Double): Polygon = Polygon.of(
            listOf(
                listOf(
                    Position(lng, lat), Position(lng + width, lat), Position(lng + width, lat + height),
                    Position(lng + width * 0.15, lat + height * 1.1), Position(lng, lat),
                ),
            ),
        )

        fun machine(
            farm: Farm,
            name: String,
            type: MachineType,
            brand: String,
            model: String,
            power: Double,
            consumption: Double,
            operator: UserAccount?,
        ): Machine {
            val machine = Machine()
            machine.farmId = farm.id
            machine.name = name
            machine.type = type
            machine.brand = brand
            machine.model = model
            machine.powerHp = power
            machine.avgConsumptionLh = consumption
            machine.operatorId = operator?.id
            return machine
        }
    }
}
