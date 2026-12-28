# The Rust library calls this method by its name.
-keep interface io.github.muhammadhanzala103.sadaa.engine.Native$Progress { *; }
-keepclassmembers class * implements io.github.muhammadhanzala103.sadaa.engine.Native$Progress { boolean onProgress(float); }
-keepclasseswithmembernames class * { native <methods>; }
