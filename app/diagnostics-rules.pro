# Reports accept only dev.echo.* Kotlin source locations and known exception types.
# Preserve class names for that filter; members may still be optimized and renamed.
-keepattributes SourceFile,LineNumberTable
-keep,allowshrinking,allowoptimization class dev.echo.**
-keep,allowshrinking,allowoptimization class androidx.media3.common.PlaybackException
-keep,allowshrinking,allowoptimization class androidx.media3.datasource.HttpDataSource$InvalidResponseCodeException
