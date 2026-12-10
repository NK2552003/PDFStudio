# ProGuard / R8 rules for PDF Tools
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Kotlinx Serialization
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.pdftools.**$$serializer { *; }
-keepclassmembers class com.pdftools.** {
    *** Companion;
}
-keepclasseswithmembers class com.pdftools.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room & WorkManager
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Apache POI, OOXML & XMLBeans (targeted reflection keeps so R8 stays fast and compact)
-keep class org.apache.xmlbeans.metadata.system.** { *; }
-keep class schemaorg_apache_xmlbeans.system.** { *; }
-keep class * extends org.apache.poi.ooxml.POIXMLDocumentPart {
    public <init>(...);
    protected <init>(...);
}
-keep class * extends org.apache.poi.ooxml.POIXMLRelation { *; }
-keep class * extends org.apache.poi.ooxml.POIXMLFactory { *; }
-keep class * implements org.apache.xmlbeans.XmlObject {
    public static final org.apache.xmlbeans.SchemaType type;
}
-keep class org.openxmlformats.schemas.**$Factory { *; }
-keep class org.openxmlformats.schemas.**.impl.** {
    public <init>(org.apache.xmlbeans.SchemaType);
}
-keep class com.fasterxml.aalto.stax.** { *; }
-keep class org.codehaus.stax2.** { *; }
-dontwarn org.apache.poi.**
-dontwarn org.apache.xmlbeans.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.apache.commons.**
-dontwarn org.openxmlformats.schemas.**
-dontwarn com.fasterxml.aalto.**
-dontwarn org.codehaus.stax2.**
-dontwarn org.etsi.**
-dontwarn org.w3.**
-dontwarn org.apache.jcp.**
-dontwarn org.apache.xml.security.**
-dontwarn org.apache.batik.**
-dontwarn net.sf.saxon.**
-dontwarn com.zaxxer.sparsebits.**
-dontwarn com.github.virtuald.**
-dontwarn javax.xml.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn java.beans.**
-dontwarn javax.imageio.**
-dontwarn javax.management.**
-dontwarn javax.naming.**
-dontwarn javax.script.**
-dontwarn java.rmi.**
-dontwarn java.sql.**

# ODF / Custom ODF & EPUB Codecs (plus guard for odfdom)
-keep class com.pdftools.core.convert.odf.** { *; }
-keep class com.pdftools.core.convert.epub.** { *; }
-keep class com.pdftools.core.convert.table.** { *; }
-dontwarn org.odftoolkit.**

# BouncyCastle (providers are registered dynamically by class name)
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.asn1.** { public *; }
-keep class org.bouncycastle.cms.** { public *; }
-keep class org.bouncycastle.cert.** { public *; }
-keep class org.bouncycastle.operator.** { public *; }
-dontwarn org.bouncycastle.**

# PDFBox-Android & OpenPDF
-keep class com.tom_roush.pdfbox.android.PDFBoxResourceLoader { *; }
-keep class com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler { *; }
-keep class * extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler { *; }
-keep class * extends com.tom_roush.pdfbox.filter.Filter { *; }
-keep class com.lowagie.text.pdf.** { public *; }
-dontwarn com.tom_roush.**
-dontwarn com.lowagie.**

# Android JavaMail / Activation / jsoup / CommonMark / AndroidSVG / TIFF / OpenCV / ML Kit
-keep class com.sun.mail.handlers.** { *; }
-keep class com.sun.mail.imap.** { *; }
-keep class com.sun.mail.pop3.** { *; }
-keep class com.sun.mail.smtp.** { *; }
-keep class javax.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.caverock.androidsvg.SVG { *; }
-keep class mil.nga.tiff.** { *; }
-keep class org.opencv.** { *; }
-dontwarn com.sun.mail.**
-dontwarn javax.mail.**
-dontwarn javax.activation.**
-dontwarn org.jsoup.**
-dontwarn org.commonmark.**
-dontwarn com.caverock.androidsvg.**
-dontwarn org.opencv.**
-dontwarn com.google.mlkit.**
-dontwarn com.google.zxing.**

# Phase 8: PrintService, Quick Settings Tile, Glance Widget, Biometric, Tesseract4Android
-keep class com.example.printer.PdfToolsPrintService { *; }
-keep class com.example.shortcuts.ScanToPdfTileService { *; }
-keep class com.example.widget.PdfToolsWidgetReceiver { *; }
-keep class com.example.widget.PdfToolsQuickWidget { *; }
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-dontwarn com.googlecode.tesseract.**
-dontwarn com.googlecode.leptonica.**
-dontwarn androidx.glance.**
-dontwarn androidx.biometric.**

# Strip verbose/debug/info logs in release builds so sensitive document details are never logged
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

