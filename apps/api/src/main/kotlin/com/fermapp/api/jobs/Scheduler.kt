package com.fermapp.api.jobs

import com.fermapp.api.common.cache.CacheService
import com.fermapp.api.common.util.Concurrency
import com.fermapp.api.common.util.Times
import com.fermapp.api.config.AppProperties
import com.fermapp.api.domain.model.RunStatus
import com.fermapp.api.domain.model.SoilStatus
import com.fermapp.api.modules.irrigation.IrrigationService
import com.fermapp.api.modules.notifications.NotificationService
import com.fermapp.api.modules.notifications.NotificationService.NotificationInput
import com.fermapp.api.modules.soil.SoilService
import com.fermapp.api.modules.weather.WeatherService
import com.fermapp.api.modules.work.RunProgress
import com.fermapp.api.modules.work.WorkService
import com.fermapp.api.modules.work.WorkViews.IrrigationView
import com.fermapp.api.modules.work.WorkViews.WorkView
import com.fermapp.api.persistence.entity.IrrigationRun
import com.fermapp.api.persistence.entity.Task
import com.fermapp.api.persistence.entity.WorkSession
import com.fermapp.api.persistence.repository.IdempotencyRecordRepository
import com.fermapp.api.persistence.repository.IrrigationRunRepository
import com.fermapp.api.persistence.repository.MachineLocationRepository
import com.fermapp.api.persistence.repository.ParcelRepository
import com.fermapp.api.persistence.repository.TaskRepository
import com.fermapp.api.persistence.repository.WorkSessionRepository
import com.fermapp.api.realtime.RealtimeEvent
import com.fermapp.api.realtime.RealtimeHub
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import org.slf4j.LoggerFactory
import org.springframework.data.domain.PageRequest
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * Background jobs (jobs/scheduler.ts). Each job takes a short lock, which expires before its next
 * run, so only one server instance executes it; a run that is still going skips the next tick.
 * JOBS_ENABLED=false turns them off on instances that must not run them.
 */
@Component
class Scheduler(
    private val properties: AppProperties,
    private val cache: CacheService,
    private val works: WorkSessionRepository,
    private val runs: IrrigationRunRepository,
    private val tasks: TaskRepository,
    private val parcels: ParcelRepository,
    private val idempotency: IdempotencyRecordRepository,
    private val locations: MachineLocationRepository,
    private val workService: WorkService,
    private val irrigationService: IrrigationService,
    private val notifications: NotificationService,
    private val weather: WeatherService,
    private val soil: SoilService,
    private val realtime: RealtimeHub,
    private val tx: TransactionTemplate,
) {

    private val running: Map<String, AtomicBoolean> = listOf(
        "progress", "task-reminders", "weather-alerts", "soil-retry", "idempotency-clean",
    ).associateWith { AtomicBoolean() }

    private fun every(name: String, intervalMs: Long, job: () -> Unit) {
        if (!properties.jobsEnabled) {
            return
        }
        val flag = running.getValue(name)
        if (!flag.compareAndSet(false, true)) {
            return
        }
        try {
            if (cache.acquireLock("job:$name", maxOf(1L, intervalMs / 1000 - 1))) {
                job()
            }
        } catch (error: RuntimeException) {
            log.error("Job failed: {}", name, error)
        } finally {
            flag.set(false)
        }
    }

    @Scheduled(fixedRate = PROGRESS_INTERVAL_MS, initialDelay = PROGRESS_INTERVAL_MS)
    fun progressJob() {
        every("progress", PROGRESS_INTERVAL_MS) { tickProgress(Times.now()) }
    }

    @Scheduled(fixedRate = REMINDER_INTERVAL_MS, initialDelay = REMINDER_INTERVAL_MS)
    fun reminderJob() {
        every("task-reminders", REMINDER_INTERVAL_MS) { sendTaskReminders(Times.now()) }
    }

    @Scheduled(fixedRate = WEATHER_INTERVAL_MS, initialDelay = WEATHER_INTERVAL_MS)
    fun weatherJob() {
        every("weather-alerts", WEATHER_INTERVAL_MS, ::checkWeatherAlerts)
    }

    @Scheduled(fixedRate = SOIL_RETRY_INTERVAL_MS, initialDelay = SOIL_RETRY_INTERVAL_MS)
    fun soilJob() {
        every("soil-retry", SOIL_RETRY_INTERVAL_MS, ::retrySoilProfiles)
    }

    @Scheduled(fixedRate = SOIL_RETRY_INTERVAL_MS, initialDelay = SOIL_RETRY_INTERVAL_MS)
    fun cleanupJob() {
        every("idempotency-clean", SOIL_RETRY_INTERVAL_MS, ::cleanIdempotency)
    }

    /** Sends live progress and completes operations that have reached 100%. */
    fun tickProgress(now: Instant) {
        // The relations the views read are loaded inside the transaction.
        val runningWork: List<WorkSession> = tx.execute {
            works.findByStatus(RunStatus.RUNNING).onEach { work ->
                work.parcel!!.name
                work.machine?.name
                work.operator!!.fullName
            }
        }!!
        for (work in runningWork) {
            val progress = RunProgress.of(work, now)
            if (progress.finished) {
                workService.complete(work.id, now)
            } else {
                works.updateProgress(work.id, progress.percent, now)
                realtime.emitToFarm(work.farmId, RealtimeEvent.WORK_PROGRESS, WorkView.of(work, now))
            }
        }
        val runningIrrigation: List<IrrigationRun> = tx.execute {
            runs.findByStatus(RunStatus.RUNNING).onEach { run -> run.parcel!!.name }
        }!!
        for (run in runningIrrigation) {
            val progress = RunProgress.of(run, now)
            if (progress.finished) {
                irrigationService.complete(run.id, now)
            } else {
                runs.updateProgress(run.id, progress.percent, now)
                realtime.emitToFarm(run.farmId, RealtimeEvent.IRRIGATION_PROGRESS, IrrigationView.of(run, now))
            }
        }
    }

    /** Notifies the assignee 24 hours before the deadline. */
    fun sendTaskReminders(now: Instant) {
        val due: List<Task> = tx.execute {
            tasks.findDueForReminder(now.plusMillis(Times.DAY_MS), PageRequest.of(0, 500)).onEach { task -> task.parcel?.name }
        }!!
        for (task in due) {
            if (tasks.markReminderSent(task.id, now) == 0) {
                continue
            }
            val parcel = task.parcel
            notifications.notify(
                NotificationInput(
                    task.farmId,
                    listOf(task.assigneeId!!),
                    null,
                    if (task.dueDate.isBefore(now)) "Task overdue" else "Deadline approaching",
                    task.title + (if (parcel != null) " on parcel " + parcel.name else "") + ".",
                    mapOf("type" to "task", "id" to task.id.toString()),
                ),
            )
        }
    }

    private fun checkWeatherAlerts() {
        val active = parcels.findByArchivedAtIsNull()
        Concurrency.mapLimit(active, 5) { parcel ->
            try {
                weather.checkParcelAlerts(parcel)
            } catch (error: RuntimeException) {
                log.warn("Alert check failed: {}", error.message)
            }
        }
    }

    private fun retrySoilProfiles() {
        val pending = parcels.findWithSoilStatus(listOf(SoilStatus.PENDING, SoilStatus.FAILED), PageRequest.of(0, 25))
        Concurrency.mapLimit(pending, 2) { parcel -> soil.refresh(parcel.id, parcel.centerLat, parcel.centerLng) }
    }

    private fun cleanIdempotency() {
        tx.executeWithoutResult {
            idempotency.deleteOlderThan(Instant.now().minusMillis(IDEMPOTENCY_RETENTION_MS))
            locations.deleteOlderThan(Instant.now().minusMillis(LOCATION_RETENTION_MS))
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(Scheduler::class.java)
        const val PROGRESS_INTERVAL_MS = 15_000L
        const val REMINDER_INTERVAL_MS = 5 * 60_000L
        const val WEATHER_INTERVAL_MS = 30 * 60_000L
        const val SOIL_RETRY_INTERVAL_MS = 6 * 3_600_000L
        const val IDEMPOTENCY_RETENTION_MS = 7 * Times.DAY_MS
        const val LOCATION_RETENTION_MS = 30 * Times.DAY_MS
    }
}
