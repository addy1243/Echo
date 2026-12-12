# The instrumentation runner references this target dependency after R8 shrinking.
-keep class androidx.tracing.Trace { *; }
