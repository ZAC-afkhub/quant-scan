# Quant Scan ProGuard Rules
-keepattributes *Annotation*, Signature
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep class com.quantscan.market.** { *; }
-keep class com.quantscan.execution.** { *; }
