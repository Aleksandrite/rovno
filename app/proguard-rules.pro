# The native Tesseract and Leptonica libraries find these entry points and callbacks by name.
-keep class com.googlecode.tesseract.android.** { *; }
-keep class com.googlecode.leptonica.android.** { *; }
-keep class zxingcpp.** { *; }
-keep class ai.onnxruntime.** { *; }
# Keep all checked methods, including developer alternatives not bound to a mode yet.
-keep class ru.rovno.limits.LimitMethodsKt { *; }
