package com.pdftools.core.invoice.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "business_profiles")
data class BusinessProfileEntity(
  @PrimaryKey val id: String,
  val name: String,
  val isDefault: Boolean = false,
  val partyJson: String,
  val updatedAtMillis: Long,
)

@Entity(tableName = "clients")
data class ClientEntity(
  @PrimaryKey val id: String,
  val name: String,
  val taxId: String = "",
  val partyJson: String,
  val updatedAtMillis: Long,
)

@Entity(tableName = "catalog_items")
data class CatalogItemEntity(
  @PrimaryKey val id: String,
  val name: String,
  val hsnSacCode: String = "",
  val unitPrice: String,
  val currencyCode: String = "EUR",
  val itemJson: String,
  val updatedAtMillis: Long,
)

@Entity(
  tableName = "invoices",
  indices = [Index(value = ["invoiceNumber"], unique = true)],
)
data class InvoiceRecordEntity(
  @PrimaryKey val id: String,
  val invoiceNumber: String,
  val invoiceType: String,
  val status: String,
  val buyerName: String,
  val issueDate: String,
  val dueDate: String,
  val currencyCode: String,
  val grossTotal: String,
  val documentJson: String,
  val lastPdfPath: String? = null,
  val updatedAtMillis: Long,
)

@Entity(tableName = "visual_templates")
data class VisualTemplateEntity(
  @PrimaryKey val id: String,
  val name: String,
  val templateJson: String,
  val updatedAtMillis: Long,
)

@Entity(tableName = "sequence_counters")
data class SequenceCounterEntity(
  @PrimaryKey val seriesKey: String,
  val pattern: String,
  val resetPolicy: String,
  val lastResetYear: Int,
  val currentNumber: Int,
)

@Entity(tableName = "recurring_schedules")
data class RecurringScheduleEntity(
  @PrimaryKey val id: String,
  val sourceInvoiceId: String,
  val invoiceTitle: String,
  val buyerName: String,
  val intervalDays: Int,
  val nextDueEpochMillis: Long,
  val active: Boolean = true,
)

@Dao
interface BusinessProfileDao {
  @Query("SELECT * FROM business_profiles ORDER BY isDefault DESC, updatedAtMillis DESC")
  fun observeAll(): Flow<List<BusinessProfileEntity>>

  @Query("SELECT * FROM business_profiles ORDER BY isDefault DESC, updatedAtMillis DESC")
  suspend fun getAll(): List<BusinessProfileEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: BusinessProfileEntity)

  @Query("UPDATE business_profiles SET isDefault = 0")
  suspend fun clearDefaults()

  @Query("DELETE FROM business_profiles WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface ClientDao {
  @Query("SELECT * FROM clients ORDER BY name ASC")
  fun observeAll(): Flow<List<ClientEntity>>

  @Query("SELECT * FROM clients ORDER BY name ASC")
  suspend fun getAll(): List<ClientEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: ClientEntity)

  @Query("DELETE FROM clients WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface CatalogItemDao {
  @Query("SELECT * FROM catalog_items ORDER BY name ASC")
  fun observeAll(): Flow<List<CatalogItemEntity>>

  @Query("SELECT * FROM catalog_items ORDER BY name ASC")
  suspend fun getAll(): List<CatalogItemEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: CatalogItemEntity)

  @Query("DELETE FROM catalog_items WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface InvoiceRecordDao {
  @Query("SELECT * FROM invoices ORDER BY updatedAtMillis DESC")
  fun observeAll(): Flow<List<InvoiceRecordEntity>>

  @Query("SELECT * FROM invoices ORDER BY updatedAtMillis DESC")
  suspend fun getAll(): List<InvoiceRecordEntity>

  @Query("SELECT * FROM invoices WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): InvoiceRecordEntity?

  @Query("SELECT * FROM invoices WHERE invoiceNumber = :number LIMIT 1")
  suspend fun getByNumber(number: String): InvoiceRecordEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: InvoiceRecordEntity)

  @Query("UPDATE invoices SET status = :status, documentJson = :documentJson, updatedAtMillis = :updatedAt WHERE id = :id")
  suspend fun updateStatus(id: String, status: String, documentJson: String, updatedAt: Long)

  @Query("DELETE FROM invoices WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface VisualTemplateDao {
  @Query("SELECT * FROM visual_templates ORDER BY updatedAtMillis DESC")
  fun observeAll(): Flow<List<VisualTemplateEntity>>

  @Query("SELECT * FROM visual_templates ORDER BY updatedAtMillis DESC")
  suspend fun getAll(): List<VisualTemplateEntity>

  @Query("SELECT * FROM visual_templates WHERE id = :id LIMIT 1")
  suspend fun getById(id: String): VisualTemplateEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: VisualTemplateEntity)

  @Query("DELETE FROM visual_templates WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Dao
interface SequenceCounterDao {
  @Query("SELECT * FROM sequence_counters ORDER BY seriesKey ASC")
  fun observeAll(): Flow<List<SequenceCounterEntity>>

  @Query("SELECT * FROM sequence_counters ORDER BY seriesKey ASC")
  suspend fun getAll(): List<SequenceCounterEntity>

  @Query("SELECT * FROM sequence_counters WHERE seriesKey = :seriesKey LIMIT 1")
  suspend fun getBySeries(seriesKey: String): SequenceCounterEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: SequenceCounterEntity)
}

@Dao
interface RecurringScheduleDao {
  @Query("SELECT * FROM recurring_schedules ORDER BY nextDueEpochMillis ASC")
  fun observeAll(): Flow<List<RecurringScheduleEntity>>

  @Query("SELECT * FROM recurring_schedules WHERE active = 1 AND nextDueEpochMillis <= :nowMillis")
  suspend fun getDue(nowMillis: Long): List<RecurringScheduleEntity>

  @Query("SELECT * FROM recurring_schedules ORDER BY nextDueEpochMillis ASC")
  suspend fun getAll(): List<RecurringScheduleEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: RecurringScheduleEntity)

  @Query("DELETE FROM recurring_schedules WHERE id = :id")
  suspend fun deleteById(id: String)
}

@Database(
  entities = [
    BusinessProfileEntity::class,
    ClientEntity::class,
    CatalogItemEntity::class,
    InvoiceRecordEntity::class,
    VisualTemplateEntity::class,
    SequenceCounterEntity::class,
    RecurringScheduleEntity::class,
  ],
  version = 1,
  exportSchema = false,
)
abstract class InvoiceDatabase : RoomDatabase() {
  abstract fun businessProfileDao(): BusinessProfileDao
  abstract fun clientDao(): ClientDao
  abstract fun catalogItemDao(): CatalogItemDao
  abstract fun invoiceRecordDao(): InvoiceRecordDao
  abstract fun visualTemplateDao(): VisualTemplateDao
  abstract fun sequenceCounterDao(): SequenceCounterDao
  abstract fun recurringScheduleDao(): RecurringScheduleDao
}
