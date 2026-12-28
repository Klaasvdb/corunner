# Leesbare foutmeldingen in logcat.
-keepattributes SourceFile,LineNumberTable
# Health Services gebruikt protobuf-lite, dat velden via reflectie leest.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-keepclassmembers class * extends androidx.health.services.client.proto.** { <fields>; }
