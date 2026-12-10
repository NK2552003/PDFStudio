package com.pdftools.core.invoice.data

import com.pdftools.core.invoice.engine.NumberSequenceEngine
import com.pdftools.core.invoice.engine.SequenceCounterState
import com.pdftools.core.invoice.engine.SequenceResetPolicy
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.BankDetails
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceReferences
import com.pdftools.core.invoice.model.InvoiceStatus
import com.pdftools.core.invoice.model.InvoiceStyleConfig
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.PaymentDetails
import com.pdftools.core.invoice.model.PaymentMeansCode
import com.pdftools.core.invoice.model.PostalAddress
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.model.TaxRegime
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

class DuplicateInvoiceNumberException(val number: String) :
  IllegalStateException("Invoice number '$number' already exists. Choose a unique number.")

@Serializable
data class InvoiceBackupBundle(
  val schemaVersion: Int = 1,
  val exportedAtMillis: Long = System.currentTimeMillis(),
  val businessProfiles: List<PartyInfo> = emptyList(),
  val clients: List<PartyInfo> = emptyList(),
  val catalogItems: List<InvoiceLineItem> = emptyList(),
  val invoices: List<InvoiceDocument> = emptyList(),
  val visualTemplates: List<VisualInvoiceTemplate> = emptyList(),
  val sequences: List<SequenceCounterState> = emptyList(),
)

data class BackupImportSummary(
  val invoicesImported: Int,
  val clientsImported: Int,
  val templatesImported: Int,
  val profilesImported: Int,
  val catalogItemsImported: Int,
)

@Singleton
class InvoiceRepository @Inject constructor(
  private val businessProfileDao: BusinessProfileDao,
  private val clientDao: ClientDao,
  private val catalogItemDao: CatalogItemDao,
  private val invoiceRecordDao: InvoiceRecordDao,
  private val visualTemplateDao: VisualTemplateDao,
  private val sequenceCounterDao: SequenceCounterDao,
  private val recurringScheduleDao: RecurringScheduleDao,
) {
  val businessProfiles: Flow<List<PartyInfo>> =
    businessProfileDao.observeAll().map { list ->
      list.mapNotNull { runCatching { json.decodeFromString<PartyInfo>(it.partyJson) }.getOrNull() }
    }

  val clients: Flow<List<PartyInfo>> =
    clientDao.observeAll().map { list ->
      list.mapNotNull { runCatching { json.decodeFromString<PartyInfo>(it.partyJson) }.getOrNull() }
    }

  val catalogItems: Flow<List<InvoiceLineItem>> =
    catalogItemDao.observeAll().map { list ->
      list.mapNotNull { runCatching { json.decodeFromString<InvoiceLineItem>(it.itemJson) }.getOrNull() }
    }

  val invoices: Flow<List<InvoiceDocument>> =
    invoiceRecordDao.observeAll().map { list ->
      list.mapNotNull { runCatching { json.decodeFromString<InvoiceDocument>(it.documentJson) }.getOrNull() }
    }

  val visualTemplates: Flow<List<VisualInvoiceTemplate>> =
    visualTemplateDao.observeAll().map { list ->
      list.mapNotNull { runCatching { json.decodeFromString<VisualInvoiceTemplate>(it.templateJson) }.getOrNull() }
    }

  val recurringSchedules: Flow<List<RecurringScheduleEntity>> =
    recurringScheduleDao.observeAll()

  suspend fun saveBusinessProfile(party: PartyInfo, setDefault: Boolean = false) {
    if (setDefault) businessProfileDao.clearDefaults()
    businessProfileDao.upsert(
      BusinessProfileEntity(
        id = party.id,
        name = party.name.ifBlank { "My Business" },
        isDefault = setDefault,
        partyJson = json.encodeToString(party),
        updatedAtMillis = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteBusinessProfile(id: String) = businessProfileDao.deleteById(id)

  suspend fun saveClient(party: PartyInfo) {
    clientDao.upsert(
      ClientEntity(
        id = party.id,
        name = party.name.ifBlank { "Unnamed Client" },
        taxId = party.primaryTaxId(),
        partyJson = json.encodeToString(party),
        updatedAtMillis = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteClient(id: String) = clientDao.deleteById(id)

  suspend fun saveCatalogItem(item: InvoiceLineItem, currencyCode: String = "EUR") {
    catalogItemDao.upsert(
      CatalogItemEntity(
        id = item.id,
        name = item.name.ifBlank { item.description.ifBlank { "Catalog Item" } },
        hsnSacCode = item.hsnSacCode,
        unitPrice = item.unitPrice.toPlainString(),
        currencyCode = currencyCode,
        itemJson = json.encodeToString(item),
        updatedAtMillis = System.currentTimeMillis(),
      )
    )
  }

  suspend fun deleteCatalogItem(id: String) = catalogItemDao.deleteById(id)

  suspend fun saveInvoice(document: InvoiceDocument, exportedPdfPath: String? = null): InvoiceDocument {
    val recalculated = TaxEngine.recalculate(document).copy(updatedAtMillis = System.currentTimeMillis())
    val existing = invoiceRecordDao.getByNumber(recalculated.invoiceNumber)
    if (existing != null && existing.id != recalculated.id) {
      throw DuplicateInvoiceNumberException(recalculated.invoiceNumber)
    }
    invoiceRecordDao.upsert(
      InvoiceRecordEntity(
        id = recalculated.id,
        invoiceNumber = recalculated.invoiceNumber,
        invoiceType = recalculated.type.name,
        status = recalculated.status.name,
        buyerName = recalculated.buyer.name,
        issueDate = recalculated.issueDate,
        dueDate = recalculated.dueDate,
        currencyCode = recalculated.currencyCode,
        grossTotal = recalculated.totals.grossTotal.toPlainString(),
        documentJson = json.encodeToString(recalculated),
        lastPdfPath = exportedPdfPath,
        updatedAtMillis = recalculated.updatedAtMillis,
      )
    )
    return recalculated
  }

  suspend fun updateInvoiceStatus(id: String, status: InvoiceStatus): InvoiceDocument? {
    val entity = invoiceRecordDao.getById(id) ?: return null
    val doc = json.decodeFromString<InvoiceDocument>(entity.documentJson)
    val now = System.currentTimeMillis()
    val updated = doc.copy(status = status, updatedAtMillis = now)
    invoiceRecordDao.updateStatus(id, status.name, json.encodeToString(updated), now)
    return updated
  }

  suspend fun deleteInvoice(id: String) = invoiceRecordDao.deleteById(id)

  suspend fun getInvoiceById(id: String): InvoiceDocument? =
    invoiceRecordDao.getById(id)?.let { json.decodeFromString<InvoiceDocument>(it.documentJson) }

  suspend fun allocateNextInvoiceNumber(
    type: InvoiceType,
    patternOverride: String? = null,
    resetPolicy: SequenceResetPolicy = SequenceResetPolicy.YEARLY,
  ): String {
    val today = LocalDate.now()
    val seriesKey = type.defaultPrefix
    val existing = sequenceCounterDao.getBySeries(seriesKey)
    val initialState = existing?.let {
      SequenceCounterState(
        seriesKey = it.seriesKey,
        pattern = patternOverride ?: it.pattern,
        resetPolicy = runCatching { SequenceResetPolicy.valueOf(it.resetPolicy) }.getOrDefault(resetPolicy),
        lastResetYear = it.lastResetYear,
        currentNumber = it.currentNumber,
      )
    } ?: SequenceCounterState(
      seriesKey = seriesKey,
      pattern = patternOverride ?: "${type.defaultPrefix}-{YYYY}-{NNNN}",
      resetPolicy = resetPolicy,
      lastResetYear = today.year,
      currentNumber = 0,
    )

    var candidateState = initialState
    var number: String
    var safety = 0
    do {
      val (nextNum, nextState) = NumberSequenceEngine.nextNumber(candidateState, today.year, today.monthValue)
      number = nextNum
      candidateState = nextState
      safety++
    } while (invoiceRecordDao.getByNumber(number) != null && safety < 500)

    sequenceCounterDao.upsert(
      SequenceCounterEntity(
        seriesKey = candidateState.seriesKey,
        pattern = candidateState.pattern,
        resetPolicy = candidateState.resetPolicy.name,
        lastResetYear = candidateState.lastResetYear,
        currentNumber = candidateState.currentNumber,
      )
    )
    return number
  }

  suspend fun duplicateInvoice(source: InvoiceDocument): InvoiceDocument {
    val nextNum = allocateNextInvoiceNumber(source.type)
    val today = LocalDate.now()
    val copy = source.copy(
      id = UUID.randomUUID().toString(),
      invoiceNumber = nextNum,
      status = InvoiceStatus.DRAFT,
      issueDate = today.toString(),
      dueDate = today.plusDays(14).toString(),
      paidAmount = BigDecimal.ZERO,
      createdAtMillis = System.currentTimeMillis(),
      updatedAtMillis = System.currentTimeMillis(),
    )
    return saveInvoice(copy)
  }

  suspend fun createCreditNoteFrom(source: InvoiceDocument): InvoiceDocument {
    val nextNum = allocateNextInvoiceNumber(InvoiceType.CREDIT_NOTE)
    val today = LocalDate.now()
    val cn = source.copy(
      id = UUID.randomUUID().toString(),
      type = InvoiceType.CREDIT_NOTE,
      status = InvoiceStatus.DRAFT,
      invoiceNumber = nextNum,
      issueDate = today.toString(),
      dueDate = today.plusDays(14).toString(),
      paidAmount = BigDecimal.ZERO,
      references = source.references.copy(precedingInvoiceNumber = source.invoiceNumber),
      notes = "Credit note referencing invoice ${source.invoiceNumber}." +
        if (source.notes.isNotBlank()) "\n${source.notes}" else "",
      createdAtMillis = System.currentTimeMillis(),
      updatedAtMillis = System.currentTimeMillis(),
    )
    return saveInvoice(cn)
  }

  suspend fun saveVisualTemplate(template: VisualInvoiceTemplate): VisualInvoiceTemplate {
    val stamped = template.copy(updatedAtMillis = System.currentTimeMillis())
    visualTemplateDao.upsert(
      VisualTemplateEntity(
        id = stamped.id,
        name = stamped.name.ifBlank { "Custom Layout" },
        templateJson = json.encodeToString(stamped),
        updatedAtMillis = stamped.updatedAtMillis,
      )
    )
    return stamped
  }

  suspend fun getVisualTemplate(id: String): VisualInvoiceTemplate? =
    visualTemplateDao.getById(id)?.let { json.decodeFromString<VisualInvoiceTemplate>(it.templateJson) }

  suspend fun deleteVisualTemplate(id: String) = visualTemplateDao.deleteById(id)

  fun exportVisualTemplateJson(template: VisualInvoiceTemplate): String = json.encodeToString(template)

  fun parseVisualTemplateJson(rawJson: String): VisualInvoiceTemplate =
    json.decodeFromString<VisualInvoiceTemplate>(rawJson)

  suspend fun saveRecurringSchedule(entity: RecurringScheduleEntity) = recurringScheduleDao.upsert(entity)

  suspend fun deleteRecurringSchedule(id: String) = recurringScheduleDao.deleteById(id)

  suspend fun exportBackupJson(): String {
    val bundle = InvoiceBackupBundle(
      businessProfiles = businessProfileDao.getAll().map { json.decodeFromString(it.partyJson) },
      clients = clientDao.getAll().map { json.decodeFromString(it.partyJson) },
      catalogItems = catalogItemDao.getAll().map { json.decodeFromString(it.itemJson) },
      invoices = invoiceRecordDao.getAll().map { json.decodeFromString(it.documentJson) },
      visualTemplates = visualTemplateDao.getAll().map { json.decodeFromString(it.templateJson) },
      sequences = sequenceCounterDao.getAll().map {
        SequenceCounterState(
          seriesKey = it.seriesKey,
          pattern = it.pattern,
          resetPolicy = runCatching { SequenceResetPolicy.valueOf(it.resetPolicy) }.getOrDefault(SequenceResetPolicy.YEARLY),
          lastResetYear = it.lastResetYear,
          currentNumber = it.currentNumber,
        )
      },
    )
    return json.encodeToString(bundle)
  }

  suspend fun importBackupJson(rawJson: String, replaceExisting: Boolean = false): BackupImportSummary {
    val bundle = json.decodeFromString<InvoiceBackupBundle>(rawJson)
    if (replaceExisting) {
      businessProfileDao.getAll().forEach { businessProfileDao.deleteById(it.id) }
      clientDao.getAll().forEach { clientDao.deleteById(it.id) }
      catalogItemDao.getAll().forEach { catalogItemDao.deleteById(it.id) }
      visualTemplateDao.getAll().forEach { visualTemplateDao.deleteById(it.id) }
      invoiceRecordDao.getAll().forEach { invoiceRecordDao.deleteById(it.id) }
    }
    bundle.businessProfiles.forEachIndexed { idx, p -> saveBusinessProfile(p, setDefault = idx == 0) }
    bundle.clients.forEach { saveClient(it) }
    bundle.catalogItems.forEach { saveCatalogItem(it) }
    bundle.visualTemplates.forEach { saveVisualTemplate(it) }
    bundle.sequences.forEach { s ->
      sequenceCounterDao.upsert(
        SequenceCounterEntity(s.seriesKey, s.pattern, s.resetPolicy.name, s.lastResetYear, s.currentNumber)
      )
    }
    bundle.invoices.forEach { inv ->
      val recalculated = TaxEngine.recalculate(inv)
      invoiceRecordDao.upsert(
        InvoiceRecordEntity(
          id = recalculated.id,
          invoiceNumber = recalculated.invoiceNumber,
          invoiceType = recalculated.type.name,
          status = recalculated.status.name,
          buyerName = recalculated.buyer.name,
          issueDate = recalculated.issueDate,
          dueDate = recalculated.dueDate,
          currencyCode = recalculated.currencyCode,
          grossTotal = recalculated.totals.grossTotal.toPlainString(),
          documentJson = json.encodeToString(recalculated),
          updatedAtMillis = recalculated.updatedAtMillis,
        )
      )
    }
    return BackupImportSummary(
      invoicesImported = bundle.invoices.size,
      clientsImported = bundle.clients.size,
      templatesImported = bundle.visualTemplates.size,
      profilesImported = bundle.businessProfiles.size,
      catalogItemsImported = bundle.catalogItems.size,
    )
  }

  companion object {
    val json: Json = Json {
      prettyPrint = true
      ignoreUnknownKeys = true
      encodeDefaults = true
    }

    fun createSampleInvoice(indianGst: Boolean = false): InvoiceDocument {
      val today = LocalDate.now()
      val base = if (indianGst) {
        InvoiceDocument(
          id = "sample-india-gst",
          type = InvoiceType.INVOICE,
          status = InvoiceStatus.DRAFT,
          invoiceNumber = "GST-${today.year}-0001",
          issueDate = today.toString(),
          dueDate = today.plusDays(15).toString(),
          currencyCode = "INR",
          languageTag = "en-IN",
          taxRegime = TaxRegime.INDIA_GST,
          seller = PartyInfo(
            name = "Aarav Tech Solutions Pvt. Ltd.",
            address = PostalAddress(
              street = "402 Indiranagar 100ft Road",
              city = "Bengaluru",
              stateOrRegion = "Karnataka",
              stateCode = "29",
              postalCode = "560038",
              countryCode = "IN",
            ),
            gstin = "29ABCDE1234F1Z5",
            email = "billing@aaravtech.in",
            phone = "+91 80 4123 9876",
            bankDetails = BankDetails(
              accountHolder = "Aarav Tech Solutions Pvt. Ltd.",
              bankName = "HDFC Bank",
              accountNumber = "50200012345678",
              ifscCode = "HDFC0000123",
              branchName = "Indiranagar",
              upiId = "aaravtech@hdfcbank",
            ),
          ),
          buyer = PartyInfo(
            name = "Vikram Logistics LLP",
            address = PostalAddress(
              street = "18 MG Road, Koramangala",
              city = "Bengaluru",
              stateOrRegion = "Karnataka",
              stateCode = "29",
              postalCode = "560034",
              countryCode = "IN",
            ),
            gstin = "29AABCV5678K1Z2",
            email = "accounts@vikramlogistics.in",
          ),
          lineItems = listOf(
            InvoiceLineItem(
              lineNumber = 1,
              name = "Cloud ERP Architecture Consulting",
              description = "Design & migration sprint (40 hrs)",
              quantity = BigDecimal("40"),
              unitCode = "HUR",
              unitLabel = "hrs",
              unitPrice = BigDecimal("2500.00"),
              taxCategory = TaxCategory.STANDARD,
              taxRatePercent = BigDecimal("18"),
              hsnSacCode = "998314",
            ),
            InvoiceLineItem(
              lineNumber = 2,
              name = "Annual Managed Support",
              description = "24x7 SLA support tier",
              quantity = BigDecimal("1"),
              unitCode = "C62",
              unitLabel = "unit",
              unitPrice = BigDecimal("25000.00"),
              taxCategory = TaxCategory.STANDARD,
              taxRatePercent = BigDecimal("18"),
              hsnSacCode = "998313",
            ),
          ),
          payment = PaymentDetails(
            paymentMeans = PaymentMeansCode.UPI,
            paymentTermsText = "Payment due within 15 days via UPI or NEFT/RTGS",
            bankDetails = BankDetails(
              accountHolder = "Aarav Tech Solutions Pvt. Ltd.",
              bankName = "HDFC Bank",
              accountNumber = "50200012345678",
              ifscCode = "HDFC0000123",
              upiId = "aaravtech@hdfcbank",
            ),
          ),
          references = InvoiceReferences(
            placeOfSupply = "29-Karnataka",
            purchaseOrderNumber = "PO-2026-442",
          ),
          notes = "Thank you for your business. Subject to Bengaluru jurisdiction.",
          footer = "Computer generated GST invoice — Aarav Tech Solutions Pvt. Ltd.",
          style = InvoiceStyleConfig(
            templateId = InvoiceTemplateId.INDIA_GST,
            accentColorHex = "#0F766E",
            showUpiQrCode = true,
            showAmountInWords = true,
          ),
        )
      } else {
        InvoiceDocument(
          id = "sample-eu-vat",
          type = InvoiceType.INVOICE,
          status = InvoiceStatus.DRAFT,
          invoiceNumber = "INV-${today.year}-0001",
          issueDate = today.toString(),
          dueDate = today.plusDays(14).toString(),
          currencyCode = "EUR",
          languageTag = "en",
          taxRegime = TaxRegime.STANDARD_VAT,
          seller = PartyInfo(
            name = "Nordic Craft Studio GmbH",
            address = PostalAddress(
              street = "Friedrichstraße 120",
              city = "Berlin",
              postalCode = "10117",
              countryCode = "DE",
            ),
            vatId = "DE123456789",
            electronicAddress = "billing@nordiccraft.de",
            email = "billing@nordiccraft.de",
            phone = "+49 30 901820",
            bankDetails = BankDetails(
              accountHolder = "Nordic Craft Studio GmbH",
              bankName = "Deutsche Bank",
              iban = "DE89370400440532013000",
              bic = "COBADEFFXXX",
            ),
          ),
          buyer = PartyInfo(
            name = "Atelier Lumière SAS",
            address = PostalAddress(
              street = "24 Rue de Rivoli",
              city = "Paris",
              postalCode = "75004",
              countryCode = "FR",
            ),
            vatId = "FR40303265045",
            electronicAddress = "ap@atelier-lumiere.fr",
            email = "ap@atelier-lumiere.fr",
          ),
          lineItems = listOf(
            InvoiceLineItem(
              lineNumber = 1,
              name = "Product Design System",
              description = "Component architecture & Figma token handoff",
              quantity = BigDecimal("16"),
              unitCode = "HUR",
              unitLabel = "hrs",
              unitPrice = BigDecimal("125.00"),
              taxCategory = TaxCategory.STANDARD,
              taxRatePercent = BigDecimal("19"),
            ),
            InvoiceLineItem(
              lineNumber = 2,
              name = "Accessibility Audit",
              description = "WCAG 2.2 AA review & remediation report",
              quantity = BigDecimal("1"),
              unitCode = "C62",
              unitLabel = "unit",
              unitPrice = BigDecimal("850.00"),
              taxCategory = TaxCategory.STANDARD,
              taxRatePercent = BigDecimal("19"),
            ),
          ),
          payment = PaymentDetails(
            paymentMeans = PaymentMeansCode.SEPA_CREDIT_TRANSFER,
            paymentTermsText = "Net 14 days via SEPA transfer",
            bankDetails = BankDetails(
              accountHolder = "Nordic Craft Studio GmbH",
              bankName = "Deutsche Bank",
              iban = "DE89370400440532013000",
              bic = "COBADEFFXXX",
            ),
          ),
          references = InvoiceReferences(
            buyerReference = "LEITWEG-991-12345-67",
            purchaseOrderNumber = "PO-8841",
          ),
          notes = "Please reference invoice number on wire transfer.",
          footer = "Nordic Craft Studio GmbH · HRB 210452 B · Amtsgericht Charlottenburg",
          style = InvoiceStyleConfig(
            templateId = InvoiceTemplateId.MODERN,
            accentColorHex = "#1D4ED8",
          ),
        )
      }
      return TaxEngine.recalculate(base)
    }
  }
}
