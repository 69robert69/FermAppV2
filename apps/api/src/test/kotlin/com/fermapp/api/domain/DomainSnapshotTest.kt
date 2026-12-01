package com.fermapp.api.domain

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonPropertyOrder
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fermapp.api.Snapshots
import com.fermapp.api.config.JacksonConfig
import com.fermapp.api.domain.crops.CropRules
import com.fermapp.api.domain.crops.CropRules.ClimateFit
import com.fermapp.api.domain.crops.CropRules.DailyTemperature
import com.fermapp.api.domain.crops.CropRules.SoilFit
import com.fermapp.api.domain.crops.Crops
import com.fermapp.api.domain.crops.Crops.SoilTexture
import com.fermapp.api.domain.economics.EconomicModels.FarmEconomics
import com.fermapp.api.domain.economics.EconomicModels.FarmParcelEconomics
import com.fermapp.api.domain.economics.EconomicModels.OperationInput
import com.fermapp.api.domain.economics.EconomicModels.OperationMachine
import com.fermapp.api.domain.economics.EconomicModels.OperationOperator
import com.fermapp.api.domain.economics.EconomicModels.RecordedCost
import com.fermapp.api.domain.economics.Economics
import com.fermapp.api.domain.economics.ImplementCatalog
import com.fermapp.api.domain.economics.Money
import com.fermapp.api.domain.fieldstatus.FieldStatusRules
import com.fermapp.api.domain.fieldstatus.FieldStatusRules.FieldTask
import com.fermapp.api.domain.geo.Geo
import com.fermapp.api.domain.geo.Geo.Polygon
import com.fermapp.api.domain.geo.Geo.Position
import com.fermapp.api.domain.intelligence.Intelligence
import com.fermapp.api.domain.intelligence.Intelligence.CostItem
import com.fermapp.api.domain.intelligence.Intelligence.CostSummaryInput
import com.fermapp.api.domain.intelligence.Intelligence.CropProgress
import com.fermapp.api.domain.intelligence.Intelligence.NextActionInput
import com.fermapp.api.domain.intelligence.Intelligence.RecentWork
import com.fermapp.api.domain.intelligence.Intelligence.WeatherSummary
import com.fermapp.api.domain.model.CostCategory
import com.fermapp.api.domain.model.CropCode
import com.fermapp.api.domain.plan.ParcelPlanner
import com.fermapp.api.domain.plan.ParcelPlanner.ParcelPlanInput
import com.fermapp.api.domain.plan.ParcelPlanner.ParcelReport
import com.fermapp.api.domain.plan.ParcelPlanner.PlanClimate
import com.fermapp.api.domain.plan.ParcelPlanner.PlanSoil
import com.fermapp.api.domain.report.ReportBuilders
import com.fermapp.api.domain.report.ReportBuilders.ReportMachine
import com.fermapp.api.domain.report.ReportBuilders.ReportParcel
import com.fermapp.api.domain.report.ReportBuilders.ReportRun
import com.fermapp.api.domain.report.ReportBuilders.ReportSeason
import com.fermapp.api.domain.report.ReportTable
import com.fermapp.api.domain.rotation.Rotation
import com.fermapp.api.domain.rotation.Rotation.CropHistoryEntry
import com.fermapp.api.domain.soil.SoilRules
import com.fermapp.api.domain.soil.SoilRules.SoilInput
import com.fermapp.api.domain.tillage.Tillage
import com.fermapp.api.domain.tillage.Tillage.TillageHistoryEntry
import com.fermapp.api.domain.tillage.Tillage.TillageSystem
import com.fermapp.api.domain.weather.WeatherRules
import com.fermapp.api.domain.weather.WeatherRules.FieldOperation
import com.fermapp.api.domain.weather.WeatherRules.ForecastHour
import com.fermapp.api.domain.work.WorkMath
import com.fermapp.api.domain.work.WorkMath.WorkParams
import java.time.Instant
import java.util.TimeZone
import java.util.TreeMap
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest

/**
 * Pins the JSON of every domain rule, written by the production ObjectMapper. The file was
 * recorded from the Java implementation; the Kotlin port must reproduce it byte for byte.
 * Maps built with Map.of iterate in a random order per JVM, so they are sorted here.
 * Run with `-Dsnapshot.update=true` to record it again after an intended change.
 */
@SpringBootTest(classes = [JacksonAutoConfiguration::class, JacksonConfig::class])
class DomainSnapshotTest {

    @Autowired
    private lateinit var mapper: ObjectMapper

    @Test
    fun `domain output matches the snapshot`() {
        val out = linkedMapOf<String, Any?>()
        enumsAndCatalogs(out)
        cropsAndRotation(out)
        geoAndSoil(out)
        weather(out)
        intelligence(out)
        tillage(out)
        fieldStatus(out)
        plan(out)
        val economics = economics(out)
        reports(out, economics)
        deserialization(out)

        Snapshots.assertMatches(mapper, "domain", out)
    }

    private fun enumsAndCatalogs(out: MutableMap<String, Any?>) {
        out["cropCatalog"] = Crops.catalog()
        out["cropCodes"] = Crops.CROP_CODES
        out["isCropCode"] = listOf(Crops.isCropCode("CORN"), Crops.isCropCode("corn"), Crops.isCropCode(null))
        out["implements"] = ImplementCatalog.IMPLEMENTS
        out["implementForSowing"] = ImplementCatalog.forOperation("SOWING").orElse(null)
        out["implementForHarvest"] = ImplementCatalog.forOperation("HARVESTING").isPresent
        out["money"] = listOf(
            Money.formatEuro(1250.0), Money.formatEuro(12450.5), Money.formatEuro(-3.456, 2),
            Money.formatEuro(null), Money.formatEuro(Double.NaN), Money.formatEuro(1234567.0, 2), Money.formatEuro(0.004),
        )
        out["toEuro"] = listOf(Money.toEuro(497.0, "RON"), Money.toEuro(10.0, "EUR"), Money.toEuro(10.0, null), Money.toEuro(10.0, "USD"))
        out["workEstimate"] = WorkMath.estimateWork(18.0, WorkParams(6.0, 8.0, 75.0), NOW)
        out["timedProgress"] = WorkMath.timedProgress(NOW, 3_600_000.0, 0.0, null, NOW.plusSeconds(1800))
        out["irrigationEstimate"] = WorkMath.estimateIrrigation(640.0, 35.0, NOW)
        out["economicLabels"] = Economics.LABELS
        out["recordedToEconomic"] = Economics.RECORDED_TO_ECONOMIC
        out["verdictLabels"] = TreeMap(Rotation.VERDICT_LABELS)
        out["fieldStateLabels"] = TreeMap(FieldStatusRules.LABELS)
        out["operationLabels"] = WeatherRules.OPERATION_LABELS
        out["cropSeasonDays"] = Intelligence.CROP_SEASON_DAYS
        out["cropCalendars"] = ParcelPlanner.CROP_CALENDARS
        out["tillageSystems"] = Tillage.SYSTEMS
    }

    private fun cropsAndRotation(out: MutableMap<String, Any?>) {
        val rotations = mutableListOf<Any?>()
        for (crop in CropCode.entries) {
            rotations.add(Rotation.evaluateRotation(crop, 2026, HISTORY))
        }
        rotations.add(Rotation.evaluateRotation(CropCode.CORN, 2026, listOf()))
        rotations.add(Rotation.evaluateRotation(CropCode.CORN, 2026, listOf(CropHistoryEntry(CropCode.ALFALFA, 2025))))
        rotations.add(
            Rotation.evaluateRotation(
                CropCode.WHEAT, 2026,
                listOf(
                    CropHistoryEntry(CropCode.ALFALFA, 2025), CropHistoryEntry(CropCode.WHEAT, 2024),
                    CropHistoryEntry(CropCode.WHEAT, 2023), CropHistoryEntry(CropCode.WHEAT, 2022),
                ),
            ),
        )
        rotations.add(
            Rotation.evaluateRotation(
                CropCode.SUNFLOWER, 2026,
                listOf(CropHistoryEntry(CropCode.RAPESEED, 2025), CropHistoryEntry(CropCode.SUNFLOWER, 2021)),
            ),
        )
        out["rotation"] = rotations
        out["rankRotation"] = Rotation.rankRotationOptions(2026, HISTORY, listOf(CropCode.WHEAT, CropCode.CORN, CropCode.SOY))

        out["recommendFull"] = CropRules.recommendCrops(
            2026, HISTORY, SoilFit(6.8, SoilTexture.LOAMY), ClimateFit(19.5, 540.0, 1600.0), null,
        )
        out["recommendEmpty"] = CropRules.recommendCrops(2026, listOf(), null, null, listOf(CropCode.OAT, CropCode.POTATO))
        out["recommendPoor"] = CropRules.recommendCrops(
            2026, HISTORY, SoilFit(4.9, SoilTexture.SANDY), ClimateFit(9.25, 280.0, null),
            listOf(CropCode.CORN, CropCode.ALFALFA, CropCode.BEET),
        )
        out["waterBalance"] = listOf(
            CropRules.waterBalance(CropCode.CORN, 320.0, 60.0, 30.0),
            CropRules.waterBalance(CropCode.CORN, 500.0, 100.0, 30.0),
            CropRules.waterBalance(CropCode.WHEAT, 380.0, 0.0, 25.0),
            CropRules.waterBalance(CropCode.SOY, -10.0, -5.0, 40.0),
        )
        out["dailyGdd"] = listOf(
            CropRules.dailyGdd(32.0, 18.0, 10.0), CropRules.dailyGdd(8.0, 2.0, 10.0), CropRules.dailyGdd(40.0, 25.0, 6.0, 30.0),
        )
        val days = (0 until 90).map { i -> DailyTemperature("2026-04-$i", (20 + i % 9).toDouble(), (8 + i % 5).toDouble()) }
        out["development"] = listOf(
            CropRules.cropDevelopment(CropCode.CORN, days.subList(0, 10)),
            CropRules.cropDevelopment(CropCode.CORN, days), CropRules.cropDevelopment(CropCode.WHEAT, days),
            CropRules.cropDevelopment(CropCode.SOY, listOf()),
        )
        out["vegetation"] = listOf(
            CropRules.vegetationHealth(0.82, 0.41), CropRules.vegetationHealth(0.45, null), CropRules.vegetationHealth(0.2, 0.05),
        )
    }

    private fun geoAndSoil(out: MutableMap<String, Any?>) {
        val field = square(26.1, 44.4, 0.01)
        val withHole = Polygon.of(listOf(field.coordinates[0], square(26.102, 44.402, 0.002).coordinates[0]))
        val bowtie = Polygon.of(
            listOf(listOf(Position(26.0, 44.0), Position(26.01, 44.01), Position(26.01, 44.0), Position(26.0, 44.01))),
        )
        out["geoMetrics"] = listOf(Geo.computeGeoMetrics(field), Geo.computeGeoMetrics(withHole))
        out["geoValidation"] = listOf(
            Geo.validatePolygon(field), Geo.validatePolygon(bowtie),
            Geo.validatePolygon(Polygon.of(listOf())),
            Geo.validatePolygon(Polygon.of(listOf(listOf(Position(26.0, 44.0), Position(26.1, 44.0))))),
            Geo.validatePolygon(Polygon.of(listOf(listOf(Position(200.0, 44.0), Position(26.1, 44.0), Position(26.1, 44.1))))),
            Geo.validatePolygon(Polygon.of(listOf(listOf(Position(26.0, 44.0), Position(26.1, 44.0), Position(26.2, 44.0))))),
        )
        out["closeRing"] = listOf(Geo.closeRing(field.coordinates[0]), Geo.closeRing(listOf()))
        out["haversine"] = Geo.haversineM(Position(26.0, 44.0), Position(26.5, 44.5))
        out["polygon"] = field

        out["soil"] = listOf(
            SoilRules.classifySoil(SoilInput(7.1, 32.0, 25.0, 19.0, 38.0, 18.0)),
            SoilRules.classifySoil(SoilInput(5.4, 12.0, 70.0, 6.0, null, null)),
            SoilRules.classifySoil(SoilInput(8.5, 52.0, 10.0, 12.0, 30.0, 35.0)),
            SoilRules.classifySoil(SoilInput(6.5, 20.0, 80.0, 22.0, null, 10.0)),
            SoilRules.classifySoil(SoilInput(5.0, 22.0, 40.0, 20.0, null, null)),
            SoilRules.classifySoil(SoilInput(6.0, 22.0, 40.0, 8.0, null, null)),
        )
        out["soilIndices"] = listOf(
            SoilRules.soilIndices(6.9, 3.2, 28.0, 30.0, 180.0), SoilRules.soilIndices(5.1, 0.8, 8.0, 78.0, 60.0),
            SoilRules.soilIndices(8.4, 5.0, 55.0, 5.0, 260.0),
        )
    }

    private fun weather(out: MutableMap<String, Any?>) {
        val hours = forecast()
        val windows = linkedMapOf<String, Any?>()
        for (operation in FieldOperation.entries) {
            val found = WeatherRules.findWorkWindows(operation, hours, 2, null)
            windows[operation.name] = found
            windows[operation.name + "-message"] = WeatherRules.bestWindowMessage(operation, found)
        }
        windows["from"] = WeatherRules.findWorkWindows(FieldOperation.FERTILIZING, hours, 1, "2026-05-21T00:00")
        windows["none"] = WeatherRules.bestWindowMessage(FieldOperation.HARVESTING, listOf())
        windows["midnight"] = WeatherRules.findWorkWindows(
            FieldOperation.SOWING,
            listOf(
                ForecastHour("2026-05-20T22:00", 18.0, 60.0, 0.0, 0.0, 9.0, null),
                ForecastHour("2026-05-20T23:00", 18.0, 60.0, 0.0, 0.0, 9.0, null),
            ),
            1, null,
        )
        out["windows"] = windows
        out["alerts"] = WeatherRules.evaluateWeatherAlerts("North field", hours)
        out["alertsLongHorizon"] = WeatherRules.evaluateWeatherAlerts("North field", hours, 60)
        out["alertsEmpty"] = WeatherRules.evaluateWeatherAlerts("Empty", listOf())
    }

    private fun intelligence(out: MutableMap<String, Any?>) {
        val sowing = Instant.parse("2026-04-05T09:00:00Z")
        val growing = Intelligence.cropProgress(CropCode.CORN, sowing, null, null, NOW)
        out["progress"] = listOf(
            growing,
            Intelligence.cropProgress(CropCode.WHEAT, null, null, Instant.parse("2026-07-10T00:00:00Z"), NOW),
            Intelligence.cropProgress(CropCode.WHEAT, NOW.plusSeconds(86400), null, null, NOW),
            Intelligence.cropProgress(
                CropCode.WHEAT, Instant.parse("2025-10-05T09:00:00Z"), null, Instant.parse("2026-05-25T00:00:00Z"), NOW,
            ),
            Intelligence.cropProgress(
                CropCode.BARLEY, Instant.parse("2025-10-01T09:00:00Z"), Instant.parse("2026-05-01T09:00:00Z"), null, NOW,
            ),
        )
        out["spraying"] = listOf(
            Intelligence.sprayingAlerts(listOf(doubleArrayOf(18.0, 20.0), doubleArrayOf(5.0, 75.0))),
            Intelligence.sprayingAlerts(listOf()), Intelligence.sprayingAlerts(listOf(doubleArrayOf(4.0, 10.0))),
        )

        val humid = WeatherSummary(82.0, 18.0, 9.0, 3, 12.0, 20.0)
        val dry = WeatherSummary(40.0, 24.0, 12.0, 0, 1.0, 38.0)
        val frost = WeatherSummary(60.0, 6.0, -2.6, 0, 0.0, 5.0)
        val early = CropProgress(Intelligence.CropProgressStatus.GROWING, 10, 170, 6, "2026-09-20T09:00:00.000Z")
        val mid = CropProgress(Intelligence.CropProgressStatus.GROWING, 60, 170, 35, "2026-09-20T09:00:00.000Z")
        val ready = CropProgress(Intelligence.CropProgressStatus.READY, 165, 170, 97, "2026-09-20T09:00:00.000Z")
        val harvested = CropProgress(Intelligence.CropProgressStatus.HARVESTED, 170, 170, 100, "2026-09-20T09:00:00.000Z")
        val sprayed = listOf(RecentWork("SPRAYING", NOW.minusSeconds(3 * 86400)))
        out["nextAction"] = listOf(
            Intelligence.nextRecommendedAction(NextActionInput(null, null, null, null, null, null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, null, humid, null, null, null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, harvested, humid, 40.0, "GOOD", null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, ready, humid, 40.0, "GOOD", null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, early, frost, null, null, null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, mid, humid, 40.0, "PROBLEM", null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, mid, humid, 22.4, "", null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.CORN, mid, dry, null, null, null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.SUNFLOWER, mid, humid, 45.0, "GOOD", null, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.WHEAT, mid, humid, 45.0, "GOOD", sprayed, NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.SUNFLOWER, early, null, null, null, listOf(), NOW)),
            Intelligence.nextRecommendedAction(NextActionInput(CropCode.SUNFLOWER, early, null, null, null, sprayed, NOW)),
        )

        val costs = CostSummaryInput(
            12.5,
            listOf(CostItem(CostCategory.SEED, 1830.456), CostItem(CostCategory.FUEL, 700.0), CostItem(CostCategory.SEED, 120.1)),
            7.5, 190.0, 88.0, 205.0,
        )
        out["costSummary"] = listOf(
            Intelligence.summarizeCosts(costs),
            Intelligence.summarizeCosts(CostSummaryInput(0.0, listOf(), null, null, null, null)),
        )
        out["parcelEconomics"] = listOf(
            Intelligence.parcelEconomics(costs, 0.0), Intelligence.parcelEconomics(costs, 15000.0),
            Intelligence.parcelEconomics(CostSummaryInput(3.0, listOf(), null, 100.0, null, null), 0.0),
        )
    }

    private fun tillage(out: MutableMap<String, Any?>) {
        val estimates = mutableListOf<Any?>()
        val advice = linkedMapOf<String, Any?>()
        for (system in TillageSystem.entries) {
            estimates.add(Tillage.estimateParcelTillage(system, 23.75))
            advice[system.name + "-corn"] = Tillage.tillageRecommendations(system, CropCode.CORN)
            advice[system.name + "-wheat"] = Tillage.tillageRecommendations(system, CropCode.WHEAT)
            advice[system.name + "-none"] = Tillage.tillageRecommendations(system, null)
        }
        out["tillageEstimates"] = estimates
        out["tillageAdvice"] = advice
        val history = listOf(TillageHistoryEntry(2024, TillageSystem.CONVENTIONAL), TillageHistoryEntry(2025, TillageSystem.NO_TILL))
        out["tillageInYear"] = listOf(
            Tillage.tillageInYear(history, 2023), Tillage.tillageInYear(history, 2024), Tillage.tillageInYear(history, 2030),
        )
        out["withTillageYear"] = Tillage.withTillageYear(history, TillageHistoryEntry(2024, TillageSystem.STRIP_TILL))
        out["withTillageYearNew"] = Tillage.withTillageYear(history, TillageHistoryEntry(2020, TillageSystem.MINIMUM_TILL))
        out["tillageParse"] = listOf(Tillage.parse("NO_TILL"), Tillage.parse("no_till"), Tillage.parse(null))
        out["tillageHistory"] = Tillage.parseTillageHistory(
            mapper.valueToTree<JsonNode>(
                listOf(
                    mapOf("year" to 2025, "system" to "NO_TILL"), mapOf("year" to "2024", "system" to "NO_TILL"),
                    mapOf("year" to 2023, "system" to "MAGIC"), mapOf("year" to 2022, "system" to "STRIP_TILL"),
                ),
            ),
        )
        out["tillageHistoryNotArray"] = Tillage.parseTillageHistory(mapper.valueToTree<JsonNode>(mapOf("a" to 1)))
    }

    /** An open task as the entity exposes it; serialised like the Java record it replaces. */
    @JsonPropertyOrder("status", "type", "dueDate")
    private class Open(private val status: String, private val type: String, private val dueDate: Instant) : FieldStatusRules.OpenTask {
        @JsonProperty("status")
        override fun status(): String = status

        @JsonProperty("type")
        override fun type(): String = type

        @JsonProperty("dueDate")
        override fun dueDate(): Instant = dueDate
    }

    private fun fieldStatus(out: MutableMap<String, Any?>) {
        val statuses = linkedMapOf<String, Any?>()
        statuses["overdue"] = FieldStatusRules.fieldStatus(TASKS.filter { it.parcelId == "p1" }, 0, NOW)
        statuses["tomorrow"] = FieldStatusRules.fieldStatus(TASKS.filter { it.parcelId == "p2" }, 0, NOW)
        statuses["today"] = FieldStatusRules.fieldStatus(TASKS.filter { it.parcelId == "p3" }, 0, NOW)
        statuses["active"] = FieldStatusRules.fieldStatus(TASKS.filter { it.parcelId == "p3" }, 1, NOW)
        statuses["activeIdle"] = FieldStatusRules.fieldStatus(listOf(), 2, NOW)
        statuses["complete"] = FieldStatusRules.fieldStatus(listOf(), 0, NOW)
        statuses["scheduled"] = FieldStatusRules.fieldStatus(listOf(TASKS[2], TASKS[5]), 0, NOW)
        out["fieldStatus"] = statuses
        out["workToTaskTypes"] = TreeMap(FieldStatusRules.WORK_TO_TASK_TYPES)
        val open = listOf(
            Open("TODO", "SOWING", NOW.plusSeconds(10 * 86400)),
            Open("TODO", "SOWING", NOW.plusSeconds(2 * 86400)), Open("DONE", "SOWING", NOW.minusSeconds(86400)),
            Open("TODO", "HERBICIDE", NOW), Open("IN_PROGRESS", "FUNGICIDE", NOW.minusSeconds(4 * 86400)),
        )
        out["taskForWork"] = listOf(
            FieldStatusRules.taskForFinishedWork(open, "SOWING", NOW).orElse(null),
            FieldStatusRules.taskForFinishedWork(open, "SPRAYING", NOW).orElse(null),
            FieldStatusRules.taskForFinishedWork(open, "HARVESTING", NOW).orElse(null),
            FieldStatusRules.taskForFinishedWork(open, "UNKNOWN", NOW).orElse(null),
        )
    }

    private fun plan(out: MutableMap<String, Any?>) {
        val soil = PlanSoil(6.4, SoilTexture.LOAMY, "Chernozem (loam)")
        val climate = PlanClimate(18.4, 520.0, 1550.0)
        val plans = linkedMapOf<String, Any?>()
        plans["corn"] = ParcelPlanner.buildParcelPlan(
            ParcelPlanInput(CropCode.CORN, "North field", 23.456, HISTORY, null, soil, climate, NOW, null, null),
        )
        plans["wheatNoData"] = ParcelPlanner.buildParcelPlan(
            ParcelPlanInput(CropCode.WHEAT, "South", 8.0, listOf(), "Tomatoes", null, null, NOW, null, null),
        )
        plans["soyRecorded"] = ParcelPlanner.buildParcelPlan(
            ParcelPlanInput(
                CropCode.SOY, "East", 12.0,
                listOf(CropHistoryEntry(CropCode.SOY, 2025), CropHistoryEntry(CropCode.ALFALFA, 2024)),
                null, PlanSoil(4.8, SoilTexture.SANDY, "Luvisol (sandy)"), PlanClimate(16.0, 900.0, null),
                NOW, 2026, null,
            ),
        )
        plans["sunflowerSown"] = ParcelPlanner.buildParcelPlan(
            ParcelPlanInput(
                CropCode.SUNFLOWER, "West", 30.0, HISTORY, null, soil, PlanClimate(21.0, 300.0, null), NOW, null,
                Instant.parse("2026-04-12T09:00:00Z"),
            ),
        )
        plans["rapeseedHarvestYear"] = ParcelPlanner.buildParcelPlan(
            ParcelPlanInput(CropCode.RAPESEED, "Hill", 5.0, HISTORY, null, soil, climate, Instant.parse("2026-09-10T08:00:00Z"), 2027, null),
        )
        out["plans"] = plans
        out["nextSeasonYear"] = listOf(
            ParcelPlanner.nextSeasonYear(NOW), ParcelPlanner.nextSeasonYear(Instant.parse("2026-08-01T00:00:00Z")),
        )
        out["planCalendar"] = ParcelPlanner.planCalendar(CropCode.BEET, NOW, null, null)
        out["rankCrops"] = ParcelPlanner.rankCropsForParcel(2026, HISTORY, soil, null)
        out["operatorReport"] = ParcelReport(
            "North field", 23.46, null, null, "Corn", CropCode.SOY, "Soybean", 88, 74,
            8.1, null, null, null, listOf("Drought."), "Irrigate.", listOf(),
        )
    }

    private class EconomicsContext(val farm: List<FarmParcelEconomics>, val summary: FarmEconomics)

    private fun economics(out: MutableMap<String, Any?>): EconomicsContext {
        val sheetJson = mapper.readTree(
            """
            {"seeds":[{"id":"s1","supplier":"Pioneer","hybrid":"P9911","unit":"SEEDS","bagSize":80000,"ratePerHa":72000,
                       "pricePerBag":245},
                      {"supplier":"Local","hybrid":"Glosa","category":"C1","unit":"KG","bagSize":25,"ratePerHa":230,
                       "pricePerBag":18.5,"bagsUsed":95},
                      "not an object"],
             "fertilizers":[{"id":"f1","product":"NPK 20-20-0","ratePerHaKg":200,"pricePerT":610,"applications":1,"n":20,"p":20},
                            {"id":"f2","product":"Urea","ratePerHaKg":150,"pricePerT":540,"applications":2,"n":46}],
             "chemicals":[{"id":"c1","product":"Adengo","kind":"HERBICIDE","dosePerHa":0.44,"unit":"L","pricePerUnit":160},
                          {"id":"c2","product":"Karate","kind":"MAGIC","dosePerHa":0.15,"unit":"KG","pricePerUnit":95,
                           "applications":2}],
             "misc":[{"id":"m1","label":"Insurance","amount":35,"basis":"PER_HA"},{"label":"Transport","amount":900}],
             "revenue":{"expectedYieldTHa":9.2,"pricePerT":190,"actualYieldTHa":8.7}}
            """.trimIndent(),
        )
        val settingsJson = mapper.readTree(
            """
            {"fuelPricePerL":1.52,"defaultLaborRate":11,
             "labor":{"u1":{"monthlySalary":1400},"u2":{"hourlyRate":13.5},"u3":"x"},
             "machines":{"m1":{"purchasePrice":120000,"residualPct":25,"depreciationYears":12,"annualHours":600,
                               "serviceCostPerYear":1800,"maintenanceCostPerYear":2400},
                         "m2":{"purchasePrice":50000,"annualHours":0}}}
            """.trimIndent(),
        )
        val sheet = Economics.parseSheet(sheetJson)
        val settings = Economics.parseSettings(settingsJson)
        out["sheet"] = sheet
        out["settings"] = settings
        out["emptySheet"] = Economics.parseSheet(null)
        out["emptySettings"] = Economics.parseSettings(mapper.readTree("[]"))

        val ops = listOf(
            OperationInput(
                "o1", "PLOWING", "COMPLETED", 23.4, 100.0, 9.5, null,
                OperationMachine("m1", "Fendt 724", "TRACTOR", 18.0), OperationOperator("u1", "Ion"), "2026-03-20T07:00:00.000Z",
            ),
            OperationInput(
                "o2", "SOWING", "RUNNING", 23.4, 40.0, 3.0, 55.0,
                OperationMachine("m2", "Seeder", "SEEDER", null), OperationOperator("u2", "Ana"), "2026-04-05T07:00:00.000Z",
            ),
            OperationInput("o3", "SPRAYING", "CANCELLED", 23.4, 0.0, 0.0, null, null, null, "2026-04-10T07:00:00.000Z"),
            OperationInput(
                "o4", "DISCING", "CANCELLED", 23.4, 30.0, 1.2, null, null, OperationOperator("u9", "X"), "2026-03-25T07:00:00.000Z",
            ),
        )
        val recorded = listOf(RecordedCost(CostCategory.IRRIGATION, 420.0), RecordedCost(CostCategory.SEED, 80.55))
        val corn = Economics.computeParcelEconomics(23.4, sheet, ops, settings, TillageSystem.MINIMUM_TILL, CropCode.CORN, recorded)
        val bare = Economics.computeParcelEconomics(10.0, Economics.parseSheet(null), listOf(), settings, null, null, null)
        val loss = Economics.computeParcelEconomics(
            4.0,
            Economics.parseSheet(
                mapper.readTree("""{"misc":[{"label":"Rent","amount":5000}],"revenue":{"expectedYieldTHa":3,"pricePerT":150}}"""),
            ),
            listOf(), settings, TillageSystem.NO_TILL, CropCode.WHEAT, listOf(),
        )
        out["parcelResult"] = corn
        out["bareResult"] = bare
        out["lossResult"] = loss
        out["insights"] = sortedMapOf(
            "corn" to Economics.economicInsights(corn, TillageSystem.MINIMUM_TILL),
            "bare" to Economics.economicInsights(bare, null),
            "loss" to Economics.economicInsights(loss, TillageSystem.NO_TILL),
            "conventional" to Economics.economicInsights(corn, TillageSystem.CONVENTIONAL),
        )
        out["fuelPerHaFor"] = listOf(
            Economics.fuelPerHaFor("PLOWING", null), Economics.fuelPerHaFor("SOWING", TillageSystem.STRIP_TILL),
            Economics.fuelPerHaFor("HARVESTING", TillageSystem.NO_TILL), Economics.fuelPerHaFor("X", null),
        )
        out["machineCost"] = listOf(
            Economics.machineHourlyCost(null, "COMBINE"), Economics.machineHourlyCost(null, null),
            Economics.machineHourlyCost(settings.machines["m1"], "TRACTOR"),
        )
        out["laborRate"] = listOf(
            Economics.laborHourlyRate(settings.labor["u1"], 9.0),
            Economics.laborHourlyRate(settings.labor["u2"], 9.0), Economics.laborHourlyRate(null, 9.0),
        )
        out["seasonOperations"] = Economics.seasonOperations(sheet, TillageSystem.CONVENTIONAL, CropCode.CORN)

        val farm = listOf(
            FarmParcelEconomics("p1", "North field", CropCode.CORN, "Corn", TillageSystem.MINIMUM_TILL, corn),
            FarmParcelEconomics("p2", "Bare", null, null, null, bare),
            FarmParcelEconomics("p3", "Hill", CropCode.WHEAT, "Wheat", TillageSystem.NO_TILL, loss),
        )
        val summary = Economics.summarizeFarmEconomics(farm)
        out["farmEconomics"] = summary
        out["farmEconomicsEmpty"] = Economics.summarizeFarmEconomics(listOf())
        return EconomicsContext(farm, summary)
    }

    private fun reports(out: MutableMap<String, Any?>, economics: EconomicsContext) {
        val parcels = listOf(
            ReportParcel("p1", "North field", "NF-1", 23.456, "Ialomita", CropCode.CORN, TillageSystem.MINIMUM_TILL),
            ReportParcel("p2", "Bare", "B-2", 10.0, null, null, null),
            ReportParcel("p3", "Hill", "H-3", 4.0, "Buzau", CropCode.WHEAT, TillageSystem.NO_TILL),
        )
        val runs = listOf(
            ReportRun("p1", "m1", "PLOWING", "COMPLETED", 23.456, 100.0, 9.5, 180.0, "2026-03-20T07:00:00.000Z"),
            ReportRun("p1", "m2", "SOWING", "RUNNING", 23.456, 40.0, 3.0, null, "2026-04-05T07:00:00.000Z"),
            ReportRun("p3", "m1", "DISCING", "CANCELLED", 4.0, 30.0, 1.0, 12.0, "2026-03-25T07:00:00.000Z"),
            ReportRun("p3", "m1", "HARVESTING", "COMPLETED", 4.0, 120.0, 2.25, 40.5, "2025-07-10T07:00:00.000Z"),
        )
        val machines = listOf(
            ReportMachine("m1", "Fendt 724", "TRACTOR", "Ion"),
            ReportMachine("m2", "Seeder", "SEEDER", null), ReportMachine("m3", "Old", "PLANE", null),
        )
        val seasons = listOf(
            ReportSeason("p1", CropCode.CORN, 190.4), ReportSeason("p3", CropCode.WHEAT, null),
            ReportSeason("p2", CropCode.CORN, 61.0), ReportSeason("missing", CropCode.SOY, 5.0),
        )

        val reports = linkedMapOf<String, Any?>()
        val parcelsReport = ReportBuilders.parcelsReport(2026, parcels, TASKS, runs, NOW)
        reports["parcels"] = parcelsReport
        reports["parcelsEmpty"] = ReportBuilders.parcelsReport(2026, listOf(), listOf(), listOf(), NOW)
        reports["machines"] = ReportBuilders.machinesReport(2026, machines, runs) { id -> "Parcel $id" }
        reports["crops"] = ReportBuilders.cropsReport(2026, parcels, seasons)
        reports["cropsEmpty"] = ReportBuilders.cropsReport(2026, parcels, listOf())
        reports["profitability"] = ReportBuilders.profitabilityReport(2026, economics.farm, economics.summary)
        val farmReport = ReportBuilders.farmReport(2026, "Demo farm", parcels, runs, TASKS, economics.summary, NOW)
        reports["farm"] = farmReport
        reports["farmNoEconomics"] = ReportBuilders.farmReport(2026, "Demo farm", parcels, runs, TASKS, null, NOW)
        reports["chartPointsParcels"] = ReportBuilders.reportChartPoints(parcelsReport, 2)
        reports["chartPointsFarm"] = ReportBuilders.reportChartPoints(farmReport, 10)
        reports["chartPointsText"] = ReportBuilders.reportChartPoints(
            ReportTable(
                "T", "P", listOf(ReportTable.Column.text("a", "A", 1.0)),
                listOf(mapOf("a" to "x", "b" to "12.5"), mapOf("a" to "y", "b" to "abc"), mapOf("a" to "z", "b" to " ")),
                null, null, ReportTable.Chart("C", "a", "b", null, null, null), null,
            ),
            5,
        )
        reports["chartPointsNone"] = ReportBuilders.reportChartPoints(
            if (farmReport.chart == null) farmReport else ReportTable("T", "P", listOf(), listOf(), null, null, null, null),
            5,
        )
        reports["columnFlags"] = listOf(ReportTable.Column.money("a", "A", 1.0).isMoney(), ReportTable.Column.text("a", "A", 1.0).isNumeric())
        out["reports"] = reports
    }

    private fun deserialization(out: MutableMap<String, Any?>) {
        out["polygonWithoutType"] = mapper.readValue("{\"coordinates\":[[[26,44.7],[26.01,44.7],[26.01,44.71]]]}", Polygon::class.java)
        out["polygonWrongType"] = mapper.readValue("{\"type\":\"Point\",\"coordinates\":[[[26,44.7]]]}", Polygon::class.java)
        out["polygonNoCoordinates"] = mapper.readValue("{\"type\":\"Polygon\"}", Polygon::class.java)
        out["polygonFromMap"] = mapper.convertValue(
            mapOf("type" to "Polygon", "coordinates" to listOf(listOf(listOf(26, 44), listOf(26.5, 44)))),
            Polygon::class.java,
        )
        out["cachedForecast"] = mapper.readValue(
            """
            [{"time":"2026-05-20T10:00","temperatureC":18,"humidityPct":60,"precipitationMm":0,
              "precipitationProbabilityPct":null,"windKmh":9,"weatherCode":null},
             {"time":"2026-05-20T11:00","temperatureC":19.5,"humidityPct":58,"precipitationMm":0.2,
              "precipitationProbabilityPct":35,"windKmh":11,"weatherCode":95},
             {"time":"2026-05-20T12:00","temperatureC":20,"humidityPct":55,"precipitationMm":0,"windKmh":12}]
            """.trimIndent(),
            object : TypeReference<List<ForecastHour>>() {},
        )
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-05-20T08:30:00Z")
        private var previousZone: TimeZone? = null

        @JvmStatic
        @BeforeAll
        fun fixZone() {
            // fieldStatus counts days in the server's zone; pin it so the snapshot is portable.
            previousZone = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Bucharest"))
        }

        @JvmStatic
        @AfterAll
        fun restoreZone() {
            TimeZone.setDefault(previousZone)
        }

        private val HISTORY = listOf(
            CropHistoryEntry(CropCode.WHEAT, 2025), CropHistoryEntry(CropCode.SOY, 2024),
            CropHistoryEntry(CropCode.CORN, 2023), CropHistoryEntry(CropCode.SUNFLOWER, 2022),
        )

        private val TASKS = listOf(
            FieldTask("t1", "Ploughing", "SOIL_PREP", "TODO", "2026-05-15T09:00:00.000Z", "p1"),
            FieldTask("t2", "Sowing", "SOWING", "IN_PROGRESS", "2026-05-20T06:00:00.000Z", "p1"),
            FieldTask("t3", "Herbicide", "HERBICIDE", "TODO", "2026-05-24T09:00:00.000Z", "p1"),
            FieldTask("t4", "Harvest", "HARVEST", "TODO", "2026-09-20T09:00:00.000Z", "p1"),
            FieldTask("t5", "Base", "FERTILIZATION", "DONE", "2026-05-01T09:00:00.000Z", "p1"),
            FieldTask("t6", "Check", "PEST_CHECK", "TODO", "2026-05-21T09:00:00.000Z", "p2"),
            FieldTask("t7", "Old", "HARVEST", "DONE", "2025-08-01T09:00:00.000Z", "p2"),
            FieldTask("t8", "Today", "PEST_CHECK", "TODO", "2026-05-20T12:00:00.000Z", "p3"),
        )

        private fun square(lng: Double, lat: Double, size: Double): Polygon = Polygon.of(
            listOf(listOf(Position(lng, lat), Position(lng + size, lat), Position(lng + size, lat + size), Position(lng, lat + size))),
        )

        private fun forecast(): List<ForecastHour> = (0 until 60).map { i ->
            val day = 20 + i / 24
            val hour = i % 24
            val time = String.format("2026-05-%02dT%02d:00", day, hour)
            val temp = 9 + hour * 0.9 - (if (i > 40) 12 else 0)
            val wind = if (i < 3) 18.0 else (4 + i % 7).toDouble()
            val rain = if (i == 14) 1.2 else if (i == 30) 0.6 else 0.0
            val probability = if (i % 5 == 0) null else (i % 11).toDouble() * 6
            val code = if (i == 20) 95 else if (i == 26) 96 else null
            ForecastHour(time, if (i == 18) 36.0 else temp, (50 + i % 30).toDouble(), rain, probability, wind, code)
        }
    }
}
