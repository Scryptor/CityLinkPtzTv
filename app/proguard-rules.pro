# kotlinx.serialization: keep generated serializers of @Serializable classes
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class tv.citylink.app.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class tv.citylink.app.**$$serializer { *; }

# Retrofit: keep API interface generic signatures for suspend functions
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface tv.citylink.app.data.api.CityLinkApi { *; }
-keep interface tv.citylink.app.camera.YardApi { *; }

# JLayer loads its synthesis table (sfd.ser) relative to JavaLayerUtils.
-keep class javazoom.jl.decoder.JavaLayerUtils { *; }

# LibVLC calls Java bindings by name from its native JNI library.
-keep class org.videolan.libvlc.** { *; }

# PDFTextStripper only reads text. PDFBox optionally renders JPEG 2000 via this decoder.
-dontwarn com.gemalto.jp2.JP2Decoder
