# long：AndroidX Test 的注解只用于测试编译和反射元数据，正式测试 APK 不需要把 JDK 注解类型带入设备运行时。
-dontwarn javax.lang.model.element.Modifier
