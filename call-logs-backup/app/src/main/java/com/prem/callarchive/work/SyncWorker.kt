package com.prem.callarchive.work

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.prem.callarchive.data.device.CallLogReader
import com.prem.callarchive.data.drive.DriveSyncManager
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val reader: CallLogReader,
    private val driveSync: DriveSyncManager
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (hasReadCallLogPermission()) {
            runCatching { reader.ingest() }
        }
        val syncResult = driveSync.sync()
        return if (syncResult.error == null) Result.success() else Result.retry()
    }

    private fun hasReadCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
}
