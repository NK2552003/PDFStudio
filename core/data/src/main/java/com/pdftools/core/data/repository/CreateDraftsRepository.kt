package com.pdftools.core.data.repository

import com.pdftools.core.data.local.JobProfileDao
import com.pdftools.core.data.local.JobProfileEntity
import com.pdftools.core.data.local.WriteDraftDao
import com.pdftools.core.data.local.WriteDraftEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CreateDraftsRepository @Inject constructor(
  private val writeDraftDao: WriteDraftDao,
  private val jobProfileDao: JobProfileDao,
) {
  fun observeWriteDrafts(): Flow<List<WriteDraftEntity>> = writeDraftDao.observeDrafts()

  suspend fun getWriteDraft(id: Long): WriteDraftEntity? = writeDraftDao.getById(id)

  suspend fun saveWriteDraft(draft: WriteDraftEntity): Long =
    writeDraftDao.upsert(draft.copy(updatedAtMillis = System.currentTimeMillis()))

  suspend fun deleteWriteDraft(id: Long) = writeDraftDao.deleteById(id)

  fun observeJobProfile(): Flow<JobProfileEntity?> = jobProfileDao.observePrimaryProfile()

  suspend fun getJobProfile(): JobProfileEntity? = jobProfileDao.getPrimaryProfile()

  suspend fun saveJobProfile(profile: JobProfileEntity) =
    jobProfileDao.upsert(profile.copy(id = 1, updatedAtMillis = System.currentTimeMillis()))
}
