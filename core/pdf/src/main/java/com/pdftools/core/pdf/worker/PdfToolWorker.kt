package com.pdftools.core.pdf.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pdftools.core.data.local.HistoryEntity
import com.pdftools.core.data.local.LibraryFileEntity
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.preferences.UserPreferencesRepository
import com.pdftools.core.data.repository.HistoryRepository
import com.pdftools.core.data.repository.LibraryRepository
import com.pdftools.core.pdf.PdfCorruptedException
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class PdfWorkTask(
  val toolId: String,
  val toolTitle: String,
  val tempFilesToCleanup: List<File> = emptyList(),
  val requiresNetwork: Boolean = false,
  val requiresUnmeteredNetwork: Boolean = false,
  val onCancelCleanup: (() -> Unit)? = null,
  val block: suspend (
    onProgress: suspend (ToolExecutionProgress) -> Unit,
    isCancelled: () -> Boolean,
  ) -> ToolExecutionResult,
)

sealed interface PdfWorkState {
  data object Idle : PdfWorkState
  data class Running(val progress: Float, val statusMessage: String) : PdfWorkState
  data class Succeeded(val result: ToolExecutionResult.Success) : PdfWorkState
  data class Failed(val error: ToolExecutionResult.Error) : PdfWorkState
  data object Cancelled : PdfWorkState
}

/**
 * Coordinates WorkManager execution for all long-running PDF operations with live progress,
 * notifications, cancellation, temp-file cleanup, Room history / library tracking,
 * and single/multi-file handoffs ("Use in another tool", Share target, File Manager).
 */
@Singleton
class PdfWorkCoordinator @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  internal val tasks = ConcurrentHashMap<String, PdfWorkTask>()
  internal val results = ConcurrentHashMap<String, ToolExecutionResult>()

  /** Optional single-file handoff for "Use result in another tool". */
  @Volatile var pendingHandoffFile: File? = null

  /** Optional multi-file handoff (e.g., File Manager multi-select -> Merge/Compress or Share Target). */
  @Volatile var pendingHandoffFiles: List<File> = emptyList()

  fun stageHandoffFiles(files: List<File>) {
    pendingHandoffFiles = files
    pendingHandoffFile = files.firstOrNull()
  }

  fun consumeHandoffFiles(): List<File> {
    val files = pendingHandoffFiles.ifEmpty { listOfNotNull(pendingHandoffFile) }
    pendingHandoffFiles = emptyList()
    pendingHandoffFile = null
    return files
  }

  fun enqueue(task: PdfWorkTask): Pair<UUID, String> {
    val jobId = UUID.randomUUID().toString()
    tasks[jobId] = task
    val builder =
      OneTimeWorkRequestBuilder<PdfToolWorker>()
        .setInputData(
          workDataOf(
            PdfToolWorker.KEY_JOB_ID to jobId,
            PdfToolWorker.KEY_TOOL_ID to task.toolId,
            PdfToolWorker.KEY_TOOL_TITLE to task.toolTitle,
          )
        )
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
        .addTag("pdf_tool_${task.toolId}")

    if (task.requiresUnmeteredNetwork) {
      builder.setConstraints(
        Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()
      )
    } else if (task.requiresNetwork) {
      builder.setConstraints(
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
      )
    }

    val request = builder.build()
    WorkManager.getInstance(context).enqueue(request)
    return request.id to jobId
  }

  fun observeWork(workId: UUID, jobId: String): Flow<PdfWorkState> =
    WorkManager.getInstance(context).getWorkInfoByIdFlow(workId).map { info ->
      if (info == null) return@map PdfWorkState.Idle
      when (info.state) {
        WorkInfo.State.ENQUEUED,
        WorkInfo.State.RUNNING,
        WorkInfo.State.BLOCKED -> {
          val fraction = info.progress.getFloat(PdfToolWorker.KEY_PROGRESS, 0f)
          val status = info.progress.getString(PdfToolWorker.KEY_STATUS) ?: "Processing..."
          PdfWorkState.Running(fraction, status)
        }
        WorkInfo.State.SUCCEEDED -> {
          when (val res = results[jobId]) {
            is ToolExecutionResult.Success -> PdfWorkState.Succeeded(res)
            is ToolExecutionResult.Error -> PdfWorkState.Failed(res)
            null -> PdfWorkState.Failed(ToolExecutionResult.Error("Result unavailable."))
          }
        }
        WorkInfo.State.FAILED -> {
          val err =
            (results[jobId] as? ToolExecutionResult.Error)
              ?: ToolExecutionResult.Error(
                info.outputData.getString(PdfToolWorker.KEY_ERROR) ?: "Processing failed."
              )
          PdfWorkState.Failed(err)
        }
        WorkInfo.State.CANCELLED -> PdfWorkState.Cancelled
      }
    }

  fun cancel(workId: UUID) {
    WorkManager.getInstance(context).cancelWorkById(workId)
  }

  fun clearJobResult(jobId: String) {
    results.remove(jobId)
    tasks.remove(jobId)
  }
}

@HiltWorker
class PdfToolWorker @AssistedInject constructor(
  @Assisted private val appContext: Context,
  @Assisted workerParams: WorkerParameters,
  private val coordinator: PdfWorkCoordinator,
  private val historyRepository: HistoryRepository,
  private val libraryRepository: LibraryRepository,
  private val preferencesRepository: UserPreferencesRepository,
) : CoroutineWorker(appContext, workerParams) {

  companion object {
    const val KEY_JOB_ID = "job_id"
    const val KEY_TOOL_ID = "tool_id"
    const val KEY_TOOL_TITLE = "tool_title"
    const val KEY_PROGRESS = "progress"
    const val KEY_STATUS = "status"
    const val KEY_ERROR = "error"
    private const val CHANNEL_ID = "pdf_tools_jobs"
  }

  override suspend fun doWork(): Result =
    withContext(Dispatchers.IO) {
      val jobId = inputData.getString(KEY_JOB_ID) ?: return@withContext Result.failure()
      val toolId = inputData.getString(KEY_TOOL_ID) ?: "unknown"
      val toolTitle = inputData.getString(KEY_TOOL_TITLE) ?: "PDF Tools"
      val task = coordinator.tasks.remove(jobId)
        ?: return@withContext Result.failure(workDataOf(KEY_ERROR to "Task expired before starting."))

      val prefs = runCatching { preferencesRepository.preferencesFlow.first() }.getOrNull()
      val notificationsEnabled = prefs?.notificationsEnabled ?: true
      val autoDeleteTemp = prefs?.autoDeleteTempFiles ?: true

      val notificationId = jobId.hashCode()
      if (notificationsEnabled) {
        ensureNotificationChannel()
        postProgressNotification(notificationId, toolTitle, "Starting...", 0)
      }

      try {
        val executionResult =
          task.block(
            { progress ->
              val clamped = progress.fraction.coerceIn(0f, 1f)
              setProgress(
                workDataOf(
                  KEY_PROGRESS to clamped,
                  KEY_STATUS to progress.statusMessage,
                )
              )
              if (notificationsEnabled) {
                postProgressNotification(
                  notificationId,
                  toolTitle,
                  progress.statusMessage,
                  (clamped * 100).toInt(),
                )
              }
            },
            { isStopped },
          )

        coordinator.results[jobId] = executionResult

        when (executionResult) {
          is ToolExecutionResult.Success -> {
            recordHistoryAndUsage(toolId, executionResult)
            if (notificationsEnabled) {
              postDoneNotification(notificationId, toolTitle, executionResult.summary.ifBlank { "Finished" })
            }
            Result.success()
          }
          is ToolExecutionResult.Error -> {
            cancelNotification(notificationId)
            Result.failure(workDataOf(KEY_ERROR to executionResult.message))
          }
        }
      } catch (ce: CancellationException) {
        runCatching { task.onCancelCleanup?.invoke() }
        cancelNotification(notificationId)
        throw ce
      } catch (oom: OutOfMemoryError) {
        cancelNotification(notificationId)
        val err = ToolExecutionResult.Error(
          message = "Not enough memory to process this file. Try closing other apps or reducing DPI/quality.",
          cause = oom,
          isOutOfMemory = true,
        )
        coordinator.results[jobId] = err
        Result.failure(workDataOf(KEY_ERROR to err.message))
      } catch (e: PdfWrongPasswordException) {
        cancelNotification(notificationId)
        val err = ToolExecutionResult.Error(
          message = e.message ?: "Incorrect password.",
          cause = e,
          isPasswordError = true,
        )
        coordinator.results[jobId] = err
        Result.failure(workDataOf(KEY_ERROR to err.message))
      } catch (e: PdfPasswordRequiredException) {
        cancelNotification(notificationId)
        val err = ToolExecutionResult.Error(
          message = e.message ?: "Password required.",
          cause = e,
          isPasswordError = true,
        )
        coordinator.results[jobId] = err
        Result.failure(workDataOf(KEY_ERROR to err.message))
      } catch (e: PdfCorruptedException) {
        cancelNotification(notificationId)
        val err = ToolExecutionResult.Error(
          message = e.message ?: "Corrupted PDF.",
          cause = e,
          isCorruptedFile = true,
        )
        coordinator.results[jobId] = err
        Result.failure(workDataOf(KEY_ERROR to err.message))
      } catch (io: IOException) {
        cancelNotification(notificationId)
        val isDiskFull = io.message?.contains("ENOSPC", ignoreCase = true) == true ||
          io.message?.contains("No space left", ignoreCase = true) == true ||
          io.message?.contains("storage space", ignoreCase = true) == true
        val err = ToolExecutionResult.Error(
          message = if (isDiskFull) {
            "Not enough free storage space to save the output file. Free up space in File Manager."
          } else {
            io.message ?: "File I/O error."
          },
          cause = io,
          isDiskFull = isDiskFull,
        )
        coordinator.results[jobId] = err
        Result.failure(workDataOf(KEY_ERROR to err.message))
      } catch (e: Exception) {
        cancelNotification(notificationId)
        val err = ToolExecutionResult.Error(
          message = e.message ?: "Processing failed.",
          cause = e,
        )
        coordinator.results[jobId] = err
        Result.failure(workDataOf(KEY_ERROR to err.message))
      } finally {
        if (autoDeleteTemp) {
          task.tempFilesToCleanup.forEach { file ->
            runCatching { if (file.exists()) file.deleteRecursively() }
          }
        }
      }
    }

  private suspend fun recordHistoryAndUsage(toolId: String, success: ToolExecutionResult.Success) {
    runCatching { preferencesRepository.recordToolUsage(toolId) }
    val primary = success.outputFiles.firstOrNull() ?: return
    val pages =
      if (success.primaryMimeType == "application/pdf") {
        runCatching {
          PDDocument.load(primary, MemoryUsageSetting.setupTempFileOnly()).use { it.numberOfPages }
        }.getOrDefault(0)
      } else {
        0
      }
    runCatching {
      historyRepository.recordOutput(
        HistoryEntity(
          toolId = toolId,
          outputFileName = primary.name,
          outputFilePath = primary.absolutePath,
          outputMimeType = success.primaryMimeType,
          fileSizeBytes = primary.length(),
          pageCount = pages,
        )
      )
    }
    if (toolId == ToolIds.CAMERA_TO_PDF || toolId == ToolIds.STRAIGHTEN_SCANS) {
      runCatching {
        libraryRepository.addLibraryFile(
          LibraryFileEntity(
            displayName = primary.name,
            filePath = primary.absolutePath,
            mimeType = success.primaryMimeType,
            fileSizeBytes = primary.length(),
            pageCount = pages,
            source = "SCANNER",
            sourceApp = "PDF Tools Scanner",
          )
        )
      }
    }
  }

  private fun canPostNotifications(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }

  private fun ensureNotificationChannel() {
    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val channel =
      NotificationChannel(
        CHANNEL_ID,
        "PDF processing jobs",
        NotificationManager.IMPORTANCE_LOW,
      )
    nm.createNotificationChannel(channel)
  }

  private fun postProgressNotification(id: Int, title: String, text: String, percent: Int) {
    if (!canPostNotifications()) return
    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val notification =
      NotificationCompat.Builder(appContext, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(title)
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(100, percent.coerceIn(0, 100), percent == 0)
        .build()
    nm.notify(id, notification)
  }

  private fun postDoneNotification(id: Int, title: String, text: String) {
    if (!canPostNotifications()) return
    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val notification =
      NotificationCompat.Builder(appContext, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle(title)
        .setContentText(text)
        .setAutoCancel(true)
        .build()
    nm.notify(id, notification)
  }

  private fun cancelNotification(id: Int) {
    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    nm.cancel(id)
  }
}
