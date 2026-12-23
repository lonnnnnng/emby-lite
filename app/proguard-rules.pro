# Keep kotlinx.serialization generated serializers
-keepclassmembers class ** {
    public static ** Companion;
}
-keep,includedescriptorclasses class com.yellowgm.emby.**$$serializer { *; }
-keepclassmembers class com.yellowgm.emby.** {
    *** Companion;
}

# long：播放器的 Compose 文件类包含状态桥接和生成的 lambda，冻结这些类及其嵌套类，避免 R8 横向合并后触发 ART VerifyError。
-keep class com.yellowgm.emby.ui.player.Player*Kt { *; }
-keep class com.yellowgm.emby.ui.player.Player*Kt$* { *; }
-keep class com.yellowgm.emby.ui.player.ComposableSingletons$Player* { *; }
