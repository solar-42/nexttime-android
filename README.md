# NextTime · Android

一本保存在手机上的个人观演日记。把想去的演出、看过的现场和散场后的照片、视频、文字放在一起。不用注册账号，离线也能记录。

**[下载 NextTime 1.0.0 APK](https://github.com/solar-42/nexttime-android/releases/download/v1.0.0/NextTime-1.0.0.apk)** · [版本记录与校验文件](https://github.com/solar-42/nexttime-android/releases) · [隐私说明](PRIVACY.md) · [iOS 版](https://github.com/solar-42/nexttime-ios)

适用于 Android 10 及以上的 ARM 手机（arm64-v8a、armeabi-v7a），无需 Google Play 服务。下载 `.apk` 后用系统安装器打开。开发者请看[源码与构建](#源码与构建)。

## 从一场演出开始

- **回忆**：新建一场演出，记下想去、线下看过或线上看过。按片段整理照片、视频和文字，也可以从 B 站分享链接进来，核对或补填标题。
- **足迹**：回看线下和线上场次。打开高德地图查看有坐标的场馆，不需要手机定位权限。
- **演出**：内置房东的猫 597 场演出资料，可按歌手、年份、城市和收藏筛选。可选联网更新，也可从设置导入其他歌手的 `.nexttime` 档案。
- **设置**：管理收件、最近删除、主题和横幅。朋友发来的回忆可以关联或复制到自己的记录中，单独收件不会改变足迹。

## 换机或从内测版迁移

**先保留旧应用。** 正式版 `cc.solar42.nexttime` 与内测版 `cc.solar42.nexttime.debug` 可以同时安装，数据分开存储。两个图标相似，可在「设置 → 关于 NextTime」通过版本号区分：正式版为 **1.0.0 (15)**。

1. 在旧版「回忆 → 更多操作 → 导出全部回忆」，确认是否包含照片视频、私人备忘和收到的回忆，保存到应用之外。
2. 在正式版「设置 → 导入 .nexttime 文件」中预览。确认是自己的备份，再点「恢复我的备份」。他人的回忆仍作为收件。
3. 核对回忆、素材和收件，再决定是否保留旧版。未关联素材、最近删除、收藏、设置和整份手动档案不随回忆导出。请另存原始媒体和手动档案文件。

`.nexttime` 文件未加密；文件互传不是云同步。请只把备份交给信任的人。

## 校验与反馈

- 1.0.0 APK SHA-256：`32f810618145be7ff8fb1196461fff5f45a70e95cb1858b3199cc42e42a10f90`
- 发布证书 SHA-256：`4db605106faead11a14039ac7d2ccfa87fcccaa2200b4af27256b28222d23954`
- [反馈问题](https://github.com/solar-42/nexttime-android/issues)：请提供机型、Android 版本、应用版本和复现步骤，不要公开个人备份、照片或密钥。

## 源码与构建

[浏览 1.0.0 (15) 源码](https://github.com/solar-42/nexttime-android/tree/source-v1.0.0) · [下载源码 ZIP](https://github.com/solar-42/nexttime-android/archive/refs/tags/source-v1.0.0.zip) · [构建与测试说明](BUILDING.md)

用 Android Studio 打开仓库根目录即可。默认构建不需要高德 Key，使用占位图，不含内置演出档案。高德地图实现和离线实现都在仓库中。构建说明中有启用地图和加载公开档案的方法。

安装包先于源码发布，因此保留原发布标签 `v1.0.0`。该 Release 底部自动生成的两个 Source code 压缩包只包含当时的说明和许可。请使用上方的 `source-v1.0.0` 源码链接。

## 资料与许可

本仓库原创代码和文档采用 [Apache-2.0](LICENSE)。应用图标、开发者头像、高德 SDK、用户内容及第三方资料不在该授权范围内。依赖及资料署名见 [NOTICE](app/src/main/assets/NOTICE.txt)，Noto Serif SC 字体子集采用 [SIL OFL 1.1](app/src/main/assets/NotoSerifSC-LICENSE.txt)。

内置资料原样取自 [solar-42/fddm r8](https://github.com/solar-42/fddm/releases/tag/catalog-r8)。感谢《房东的猫演出现场记录等资料全集》的主要维护者蛋黄猫、Ray 和参与整理、核对、分享的歌迷。[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 仅适用于贡献者有权授权的原创整理成果。原表、视频和其他第三方内容仍归原权利人，详见[数据使用说明](https://github.com/solar-42/fddm/blob/catalog-r8/DATA_POLICY.md)。本项目不是艺人官方应用。
