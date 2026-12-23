# Keep kotlinx.serialization generated serializers
-keepclassmembers class ** {
    public static ** Companion;
}
-keep,includedescriptorclasses class com.yellowgm.emby.**$$serializer { *; }
-keepclassmembers class com.yellowgm.emby.** {
    *** Companion;
}

# long：播放器主组合函数参数较多，保留其原始字节码，避免 R8 横向合并后触发 ART VerifyError。
-keep class com.yellowgm.emby.ui.player.PlayerScreenKt { *; }
