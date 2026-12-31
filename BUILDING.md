# 构建 NextTime Android 1.0.1 (16)

源码标签为 `source-v1.0.1`。如果只想安装应用，请[下载已签名的正式 APK](https://github.com/solar-42/nexttime-android/releases/tag/v1.0.1)，不需要以下步骤。

## 在本机运行

用 Android Studio 打开含 `settings.gradle.kts` 的目录。安装 Android SDK Platform 37.0（`android-37.0`），使用 Android Studio 自带的 JBR（本版验证使用 JBR 25）。命令行构建时设置 `JAVA_HOME` 指向 JDK、`ANDROID_HOME` 指向 Android SDK。项目使用 Gradle Wrapper 9.4.1、Android Gradle Plugin 9.2.1，Java 编译目标为 17。

在仓库根目录执行以下命令。Windows 下将 `./gradlew` 换为 `gradlew.bat`。首次构建需要联网下载 Gradle 和依赖；`-PofflineOnly` 控制的是应用功能，不是依赖下载。

```sh
./gradlew -PofflineOnly :app:testDebugUnitTest :app:assembleDebug
```

安装 `app/build/outputs/apk/debug/app-debug.apk` 到 Android 10（API 29）或更高版本的设备。Debug 包名为 `cc.solar42.nexttime.debug`，与正式版分开存储数据。如果已安装其他签名的内测版，请先导出并核对备份，不要直接卸载。

- `app/src/main`：界面、日记、媒体、演出资料、分享与 `.nexttime` 导入导出。
- `app/src/offline` 和 `app/src/amap`：离线场馆页和高德地图实现。不配置 Key 时，Debug 默认使用离线实现。
- `app/src/test` 和 [docs/test-fixtures](docs/test-fixtures/README.md)：JVM 测试及合成的跨端样例。未提供 r8 内置资料、r6–r9 更新测试文件和 iOS 大批量导出样例时，相关测试会跳过。

## 可选：在 Debug 版启用高德地图

在[高德开放平台](https://lbs.amap.com/)为包名 `cc.solar42.nexttime.debug` 和自己的调试证书申请 Android Key。可以用 `./gradlew :app:signingReport` 查看本机 debug 证书的 SHA-1。保留根目录 `local.properties` 中原有的 SDK 设置，另加一行：

```properties
AMAP_ANDROID_DEBUG_KEY=替换为你自己的调试Key
```

运行 `./gradlew :app:assembleDebug`，不要传 `-PofflineOnly`。有效格式为 32 位英文字母或数字；配置后将引入高德 SDK 并启用联网功能。Key 会写入本机构建的应用，请勿提交 `local.properties` 或分发带有调试 Key 的 APK。

## 可选：在 Debug 版内置 597 场演出资料

从 [fddm catalog-r8](https://github.com/solar-42/fddm/releases/tag/catalog-r8) 下载下表中的三个附件，按 `app/build.gradle.kts` 的 `pinned` 清单核对 SHA-256。将文件原样放入 `app/src/internal/assets/` 并按下表改名，然后重新构建 Debug。不要解压或重新压缩快照。

| 下载文件 | 本地文件名 |
| --- | --- |
| `latest.json` | `fddm-seed-channel.bin` |
| `manifest.json` | `fddm-seed-manifest.bin` |
| `snapshot.ndjson.gz` | `fddm-seed-snapshot.bin` |

资料使用范围和署名见 [README](README.md#资料与许可)。请不要将个人备份放入资源目录。

## 与正式 APK 的区别

`./gradlew :app:assembleRelease` 默认生成未签名的 `1.0.1-offline` 版本，不加载 `src/internal`。正式包的图标和头像没有随源码分发，公开工程使用 XML 占位图。签名私钥、高德 Key、个人数据和本机构建配置均不在仓库中。

离线构建不含应用更新入口或安装请求权限。自行签名的构建不能通过应用内更新安装官方包。

`-PofficialRelease` 和 `-PreleaseRehearsal` 是维护者的发布和演练模式，要求指定摘要的资料、图标及头像；正式模式还需要独立的发布 Key。公开工程不能直接复刻官方签名的 APK。分发自己的版本时，请使用自己的应用 ID、品牌资源、服务 Key 和签名，并遵守对应的许可与服务条款。
