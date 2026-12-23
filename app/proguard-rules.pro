# Native code looks these classes and members up by name.
-keep class org.opencv.** { *; }
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
# PDFBox refers to optional desktop and JPEG 2000 classes that are not on Android.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
