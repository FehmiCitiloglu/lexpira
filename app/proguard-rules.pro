# Project-specific ProGuard rules for Lexpira release builds.

# PDFBox-Android optional JPEG-2000 (JPXFilter) codec is intentionally omitted to avoid
# native OpenJPEG .so binaries and preserve 16 KiB page-size compliance.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

# Keep PDFBox-Android encryption handlers and BouncyCastle providers loaded reflectively.
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
