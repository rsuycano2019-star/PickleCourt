# Keep Gson-serialized engine + entity models (only used if minify is enabled)
-keep class com.picklecourt.app.engine.** { *; }
-keep class com.picklecourt.app.data.db.** { *; }
-keepattributes Signature
-keepattributes *Annotation*
