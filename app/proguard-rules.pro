# Kitsch R8 / ProGuard rules
# Library dependencies (Hilt, Room, Retrofit, OkHttp, Kotlinx Serialization, Tink, Coil)
# ship their own consumer rules automatically.

# Preserve Kotlin metadata for reflection-based serializers / Retrofit suspend signatures
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, Signature, InnerClasses, EnclosingMethod
