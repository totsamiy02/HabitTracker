package com.yaroslav.habittracker.settings

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.yaroslav.habittracker.HabitTrackerApplication
import com.yaroslav.habittracker.R
import com.yaroslav.habittracker.habits.HabitDatabase
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class BackupFrequency(val label: Int, val days: Long) {
    Off(R.string.auto_backup_off, 0), Weekly(R.string.auto_backup_weekly, 7), Monthly(R.string.auto_backup_monthly, 30)
}

internal data class AutoBackupStatus(
    val folder: Uri?,
    val folderName: String?,
    val frequency: BackupFrequency,
    val lastCopy: Long,
    val failed: Boolean,
    val writing: Boolean = false,
)

internal const val AUTOMATIC_BACKUP_JOB = 29017
private val backupNameDate = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

internal class AutomaticBackup(private val context: Context, database: HabitDatabase) {
    private val resolver = context.contentResolver
    private val exporter = BackupExporter(database.habits(), resolver)
    private val preferences = context.getSharedPreferences("automatic_backup", Context.MODE_PRIVATE)
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(AutoBackupStatus(
        folder = preferences.getString("folder", null)?.let(Uri::parse),
        folderName = preferences.getString("folderName", null),
        frequency = BackupFrequency.entries.firstOrNull { it.name == preferences.getString("frequency", null) }
            ?: BackupFrequency.Off,
        lastCopy = preferences.getLong("last", 0),
        failed = preferences.getBoolean("failed", false),
    ))
    val state = mutable.asStateFlow()

    suspend fun configure(folder: Uri?, frequency: BackupFrequency): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val previous = state.value
            try {
                require(folder != null || frequency == BackupFrequency.Off)
                if (folder != null && !hasWriteGrant(folder)) {
                    require(folder.scheme == "content" && DocumentsContract.isTreeUri(folder))
                    resolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                check(folder == null || hasWriteGrant(folder))
                val label = when {
                    folder == null -> null
                    folder == previous.folder -> previous.folderName
                    else -> folderLabel(folder)
                }
                val next = previous.copy(
                    folder = folder, folderName = label, frequency = frequency,
                    lastCopy = previous.lastCopy.takeIf { folder == previous.folder } ?: 0L,
                    failed = false,
                )
                if (frequency != previous.frequency || folder != previous.folder || scheduler.getPendingJob(AUTOMATIC_BACKUP_JOB) == null) {
                    schedule(frequency)
                }
                if (!preferences.edit().putString("folder", folder?.toString())
                        .putString("folderName", label).putString("frequency", frequency.name)
                        .putLong("last", next.lastCopy).putBoolean("failed", false).commit()
                ) {
                    runCatching { schedule(previous.frequency) }
                    throw IOException("Could not save backup preference")
                }
                mutable.value = next
                if (previous.folder != null && previous.folder != folder) releaseGrant(previous.folder)
                true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (folder != null && folder != previous.folder) releaseGrant(folder)
                false
            }
        }
    }

    private fun schedule(frequency: BackupFrequency) {
        if (frequency == BackupFrequency.Off) {
            scheduler.cancel(AUTOMATIC_BACKUP_JOB)
            return
        }
        val job = JobInfo.Builder(AUTOMATIC_BACKUP_JOB, ComponentName(context, AutomaticBackupService::class.java))
            .setPeriodic(TimeUnit.DAYS.toMillis(frequency.days))
            .setPersisted(true)
            .build()
        check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS)
    }

    suspend fun createCopy(automatic: Boolean): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val current = state.value
            val folder = current.folder ?: return@withLock false
            if (automatic && current.frequency == BackupFrequency.Off) return@withLock false
            mutable.value = current.copy(writing = true)
            var pending: Uri? = null
            try {
                check(hasWriteGrant(folder))
                val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                val label = "HabitTracker-" + LocalDateTime.now().format(backupNameDate) + "-" +
                    UUID.randomUUID().toString().take(6) + ".json"
                val item = DocumentsContract.createDocument(resolver, parent, "application/json", label)
                    ?: throw IOException("Could not create document")
                pending = item
                exporter.writeTo(item)
                coroutineContext.ensureActive()
                pending = null
                val at = System.currentTimeMillis()
                preferences.edit().putLong("last", at).putBoolean("failed", false).apply()
                mutable.value = current.copy(lastCopy = at, failed = false)
                true
            } catch (error: CancellationException) {
                mutable.value = current
                throw error
            } catch (_: Exception) {
                preferences.edit().putBoolean("failed", true).apply()
                mutable.value = current.copy(failed = true)
                false
            } finally {
                val partial = pending
                if (partial != null) withContext(NonCancellable) {
                    runCatching { DocumentsContract.deleteDocument(resolver, partial) }
                }
            }
        }
    }

    private fun hasWriteGrant(folder: Uri): Boolean =
        resolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }

    private fun releaseGrant(folder: Uri) {
        runCatching { resolver.releasePersistableUriPermission(folder, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    private fun folderLabel(folder: Uri): String {
        val documentId = DocumentsContract.getTreeDocumentId(folder)
        val root = DocumentsContract.buildDocumentUriUsingTree(folder, documentId)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(root, columns, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: documentId.substringAfterLast('/').substringAfterLast(':')
    }
}

class AutomaticBackupService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running?.cancel()
        running = scope.launch {
            val app = application as HabitTrackerApplication
            app.automaticBackup.createCopy(automatic = true)
            jobFinished(params, false)
            running = null
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
