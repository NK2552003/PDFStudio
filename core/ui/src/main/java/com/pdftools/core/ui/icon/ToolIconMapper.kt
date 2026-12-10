package com.pdftools.core.ui.icon

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.DynamicForm
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HideSource
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.ui.graphics.vector.ImageVector
import com.pdftools.core.data.model.ToolIcon

fun ToolIcon.toImageVector(): ImageVector =
  when (this) {
    ToolIcon.MERGE -> Icons.AutoMirrored.Rounded.CallMerge
    ToolIcon.SPLIT -> Icons.AutoMirrored.Rounded.CallSplit
    ToolIcon.COMPRESS -> Icons.Rounded.Compress
    ToolIcon.EDIT -> Icons.Rounded.Edit
    ToolIcon.SIGN -> Icons.Rounded.Draw
    ToolIcon.CREATE_PDF -> Icons.AutoMirrored.Rounded.NoteAdd
    ToolIcon.WRITE_PDF -> Icons.Rounded.EditNote
    ToolIcon.CAMERA_SCAN -> Icons.Rounded.CameraAlt
    ToolIcon.STRAIGHTEN -> Icons.Rounded.AutoFixHigh
    ToolIcon.WEBPAGE -> Icons.Rounded.Language
    ToolIcon.IMAGES_TO_PDF -> Icons.Rounded.AddPhotoAlternate
    ToolIcon.COLLAGE -> Icons.Rounded.Collections
    ToolIcon.CARD -> Icons.Rounded.Badge
    ToolIcon.FORM -> Icons.Rounded.DynamicForm
    ToolIcon.JOB_APPLICATION -> Icons.Rounded.WorkOutline
    ToolIcon.QR_CODE -> Icons.Rounded.QrCode2
    ToolIcon.INVOICE -> Icons.Rounded.ReceiptLong
    ToolIcon.INVOICE_VISUAL -> Icons.Rounded.DashboardCustomize
    ToolIcon.E_INVOICE -> Icons.Rounded.RequestQuote
    ToolIcon.PDF_TO_EINVOICE -> Icons.Rounded.Transform
    ToolIcon.XML_TO_PDF -> Icons.Rounded.Code
    ToolIcon.VALIDATE_EINVOICE -> Icons.Rounded.FactCheck
    ToolIcon.ANNOTATE -> Icons.Rounded.Style
    ToolIcon.FILL_FORM -> Icons.Rounded.TextFields
    ToolIcon.MAKE_FILLABLE -> Icons.Rounded.DynamicForm
    ToolIcon.WATERMARK -> Icons.Rounded.BrandingWatermark
    ToolIcon.PAGE_NUMBERS -> Icons.Rounded.FormatListNumbered
    ToolIcon.HEADER_FOOTER -> Icons.Rounded.ViewHeadline
    ToolIcon.OVERLAY -> Icons.Rounded.Layers
    ToolIcon.CROP -> Icons.Rounded.Crop
    ToolIcon.PAGE_SIZE -> Icons.Rounded.AspectRatio
    ToolIcon.EDIT_INFO -> Icons.Rounded.EditNote
    ToolIcon.PDF_INFO -> Icons.Rounded.Info
    ToolIcon.ASSEMBLE -> Icons.Rounded.PostAdd
    ToolIcon.REARRANGE -> Icons.Rounded.ViewCarousel
    ToolIcon.REMOVE_PAGES -> Icons.Rounded.DeleteSweep
    ToolIcon.EXTRACT_PAGES -> Icons.Rounded.FileCopy
    ToolIcon.ROTATE -> Icons.AutoMirrored.Rounded.RotateRight
    ToolIcon.PAGES_PER_SHEET -> Icons.Rounded.GridView
    ToolIcon.PRINT -> Icons.Rounded.Print
    ToolIcon.BOOKLET -> Icons.AutoMirrored.Rounded.MenuBook
    ToolIcon.POSTER -> Icons.Rounded.GridOn
    ToolIcon.HALVE -> Icons.Rounded.VerticalSplit
    ToolIcon.BOOKMARK -> Icons.Rounded.BookmarkAdd
    ToolIcon.EXTRACT_IMAGES -> Icons.Rounded.PhotoLibrary
    ToolIcon.COPY_TEXT -> Icons.Rounded.ContentCopy
    ToolIcon.GRAYSCALE -> Icons.Rounded.FilterBAndW
    ToolIcon.INVERT_COLORS -> Icons.Rounded.InvertColors
    ToolIcon.WEB_OPTIMIZE -> Icons.Rounded.Speed
    ToolIcon.OCR -> Icons.Rounded.DocumentScanner
    ToolIcon.REPAIR -> Icons.Rounded.Build
    ToolIcon.RASTERIZE -> Icons.Rounded.Image
    ToolIcon.FLATTEN -> Icons.Rounded.LayersClear
    ToolIcon.PDF_A -> Icons.Rounded.Verified
    ToolIcon.PROTECT -> Icons.Rounded.Lock
    ToolIcon.UNLOCK -> Icons.Rounded.LockOpen
    ToolIcon.REDACT -> Icons.Rounded.HideSource
    ToolIcon.REMOVE_METADATA -> Icons.Rounded.CleaningServices
    ToolIcon.PASSWORD_GEN -> Icons.Rounded.Key
    ToolIcon.VIEW_PDF -> Icons.Rounded.Visibility
    ToolIcon.COMPARE -> Icons.AutoMirrored.Rounded.CompareArrows
    ToolIcon.SEARCH_PDF -> Icons.Rounded.FindInPage
    ToolIcon.CHECK_PDFA -> Icons.Rounded.FactCheck
    ToolIcon.VERIFY_SIGN -> Icons.Rounded.VerifiedUser
    ToolIcon.VIEWER_PREFS -> Icons.Rounded.Tune
    ToolIcon.CONVERTER_HUB -> Icons.Rounded.SwapHoriz
    ToolIcon.CONVERT_TO_PDF -> Icons.Rounded.PictureAsPdf
    ToolIcon.CONVERT_FROM_PDF -> Icons.Rounded.Transform
    ToolIcon.WORD -> Icons.Rounded.Description
    ToolIcon.POWERPOINT -> Icons.Rounded.Slideshow
    ToolIcon.EXCEL -> Icons.Rounded.TableChart
    ToolIcon.PUBLISHER -> Icons.AutoMirrored.Rounded.Article
    ToolIcon.IMAGE_FILE -> Icons.Rounded.Image
    ToolIcon.TEXT_FILE -> Icons.AutoMirrored.Rounded.Article
    ToolIcon.CODE_MARKUP -> Icons.Rounded.Code
    ToolIcon.EMAIL_FILE -> Icons.Rounded.Email
    ToolIcon.EBOOK_FILE -> Icons.AutoMirrored.Rounded.LibraryBooks
    ToolIcon.CONVERT_IMAGE -> Icons.Rounded.Transform
    ToolIcon.PRINTER_SERVICE -> Icons.Rounded.Print
    ToolIcon.READER -> Icons.AutoMirrored.Rounded.MenuBook
    ToolIcon.FILE_MANAGER -> Icons.Rounded.FolderOpen
  }
