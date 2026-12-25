# 宿舍电量 (CNU Power Android)

基于 Kotlin + Jetpack Compose 开发的校园宿舍电量查询 Android 应用（当前版本 `v1.1.3`）。

## 主要特性
- 宿舍电表剩余电量查询与提醒
- Material 3 / Jetpack Compose 界面
- WorkManager 后台定时检测与通知
- 兼容 Go WebAssembly / tsbridge 桥接层

## 构建说明
在项目根目录运行：
```bash
./gradlew assembleRelease
```
*(如需自定义发布签名，请在本机根目录放置 `dormpower-release.jks`，该文件已在 `.gitignore` 中排除。)*
