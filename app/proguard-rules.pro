# Keep kotlinx.serialization generated serializers
-keepclassmembers class ** {
    public static ** Companion;
}
-keep,includedescriptorclasses class com.yellowgm.emby.**$$serializer { *; }
-keepclassmembers class com.yellowgm.emby.** {
    *** Companion;
}
