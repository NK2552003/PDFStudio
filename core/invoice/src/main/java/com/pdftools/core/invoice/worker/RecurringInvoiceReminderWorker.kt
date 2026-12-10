package com.pdftools.core.invoice.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pdftools.core.invoice.data.RecurringScheduleDao
import com.pdftools.core.invoice.data.RecurringScheduleEntity
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltWorker
class RecurringInvoiceReminderWorker @AssistedInject constructor(
  @Assisted private val appContext: Context,
  @Assisted workerParams: WorkerParameters,
  private val recurringScheduleDao: RecurringScheduleDao,
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    val now = System.currentTimeMillis()
    val dueSchedules = recurringScheduleDao.getDue(now)
    if (dueSchedules.isEmpty()) return Result.success()

    ensureChannel()
    val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    for (schedule in dueSchedules) {
      if (canPost) {
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
          .setSmallIcon(android.R.drawable.ic_menu_agenda)
          .setContentTitle("Recurring invoice due")
          .setContentText("Create next invoice based on ${schedule.invoiceTitle} for ${schedule.buyerName}")
          .setPriority(NotificationCompat.PRIORITY_DEFAULT)
          .setAutoCancel(true)
          .build()
        runCatching {
          NotificationManagerCompat.from(appContext).notify(schedule.id.hashCode(), notification)
        }
      }
      val nextDue = now + schedule.intervalDays.coerceAtLeast(1) * 86_400_000L
      recurringScheduleDao.upsert(schedule.copy(nextDueEpochMillis = nextDue))
    }
    return Result.success()
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val mgr = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
      if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
        mgr.createNotificationChannel(
          NotificationChannel(
            CHANNEL_ID,
            "Invoice Reminders",
            NotificationManager.IMPORTANCE_DEFAULT,
          ).apply {
            description = "Local reminders for recurring invoices"
          }
        )
      }
    }
  }

  companion object {
    const val CHANNEL_ID = "pdftools_invoice_reminders"
    const val UNIQUE_WORK_NAME = "pdftools_recurring_invoice_reminders"
  }
}

@Singleton
class RecurringInvoiceScheduler @Inject constructor(
  @ApplicationContext private val appContext: Context,
) {
  fun ensureDailyReminderCheck() {
    val request = PeriodicWorkRequestBuilder<RecurringInvoiceReminderWorker>(12, TimeUnit.HOURS).build()
    WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
      RecurringInvoiceReminderWorker.UNIQUE_WORK_NAME,
      ExistingPeriodicWorkPolicy.KEEP,
      request,
    )
  }

  fun scheduleOneTimeReminder(schedule: RecurringScheduleEntity) {
    val delayMs = (schedule.nextDueEpochMillis - System.currentTimeMillis()).coerceAtLeast(60_000L)
    val request = OneTimeWorkRequestBuilder<RecurringInvoiceReminderWorker>()
      .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
      .build()
    WorkManager.getInstance(appContext).enqueueUniqueWork(
      "recurring_invoice_${schedule.id}",
      ExistingWorkPolicy.REPLACE,
      request,
    )
    ensureDailyReminderCheck()
  }
}
