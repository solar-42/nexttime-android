# `.nexttime` 跨端兼容基线

这些合成文件仅供 JVM 测试使用，不随 APK 分发。前十份样例由 [NextTime iOS v1.1.0](https://github.com/solar-42/nexttime-ios/tree/v1.1.0)（`3998066f55e3193064b1890a5ad68d30af907804`）和 fddm（`64bca2094152058e19891ccc31a236d8eb3e86c9`）互操作测试生成，包括 4 份 JavaScript 样例和 6 份 Swift 样例。

## 文件及预期

[manifest.json](manifest.json) 记录文件字节数、整文件 SHA-256、外层和私有范围、content 版本、根事件数、公共记录数及媒体条目数。Android 测试应独立读取文件，不要从本清单填充解析结果。每个测试使用干净的临时库；有些文件源于同一演出，混合导入会触发去重。

| 文件（均为 `.nexttime`） | 核心断言 |
|---|---|
| `js-public` | v3 公共分区，含 tombstone；不创建私人日记。 |
| `js-combined` | v3 公共和私人混合；收件不算本人到场。 |
| `js-single-event` | v3 `public_event` 带演出图片，保留来源。 |
| `js-library` | v4 `library_export`，单根事件也按多场包语义接收。 |
| `swift-public_event` | v3 仅演出资料，不包含私人素材或回忆。 |
| `swift-fragments` | v3 仅选中片段，不能带出私人备忘。 |
| `swift-full_event` | v3 完整回忆，两个片段与备忘，重复接收不新增。 |
| `swift-reshared-event` | v3 转发演出图片保留原始来源。 |
| `swift-library` | v4 两场共用一个媒体条目，恢复后引用完整。 |
| `swift-library-with-public-photo` | v4 含公共图片，保留演出引用。 |

部分最小媒体只用于字节和引用测试，不可当作真实图片解码或视频播放验收。测试副本可用于构造截断、尾部附加字节、错误长度及损坏媒体等反例，原文件只读。不要把这些测试资料装入发行包。

## 独立文字样例

`text/swift-text.nexttime` 由 iOS 1.1.0 核心生成，包含一条虚构回忆「来自 iOS 🎵」。该文件独立于上述清单，共 2,142 字节，SHA-256 为 `d79b7c67ef392079b9d6f318a1bc97ecd212aa3e20c12d0c8e24f72fc1f2cec8`。

**出处与许可**：NextTime iOS，Copyright 2026 Solar42 and contributors；fddm contributors，`solar-42/fddm`。测试数据由上游脚本和原创测试构造，见 [Apache-2.0](LICENSE-Apache-2.0.txt)。未随样例复制真实演出发布包、相册或私人回忆。实际目录和第三方内容不由此许可授权。
