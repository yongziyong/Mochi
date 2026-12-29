# Mochi（麻薯）

安卓 AI 陪伴小手机：纯本地运行的原生应用（Kotlin / Jetpack Compose），中文界面、会变色的液态玻璃风格。角色有日程、情绪、记忆与关系成长，还有互动故事、朋友圈、日记、宠物、礼物、语音通话等玩法。

当前版本：**v0.1.7**（versionCode 7，arm64-v8a，Android 10+ / minSdk 29）

## 下载

- 最新版成品在 [Releases](https://github.com/yongziyong/Mochi/releases)（仓库只保留最新版）。
- 主力为瘦身版（约 111MB）：离线语音/向量模型不随包，首次使用在 App 内「设置」主页顶部「组件下载」单独下载（语音识别约 73MB、向量记忆约 23MB），带下载按键、进度、暂停/继续、断点续传，加速通道可选：自动最快 / gh-proxy / 直连 GitHub / ghfast 镜像。下载后重启 App 生效。
- 更新为整包重新下载覆盖安装，数据保留（签名一致时）。

## 使用

1. 安装后在「设置」填入任意 **OpenAI 兼容**接口的地址、Key 与模型名即可聊天，例如火山方舟、DeepSeek、智谱等，换模型只改这三项。Key 只保存在本机加密存储，不进仓库、不上传。
2. 聊天可查资料（联网搜索工具，可在设置开关）、可做轻任务（日历提醒、约定记事/待办）。
3. 流行功能：语音通话打断、识图聊天（需视觉模型）、主动搭话、一起听歌/看剧陪伴模式、桌面小组件（宠物/状态/朋友圈）。

智能程度取决于所填模型；本应用是陪伴前端，不内置、不代理任何模型服务，也没有自建服务器，数据只存在设备本地，无 GMS 依赖。

## v0.1.7 变更

- 选角色进聊天闪退修复：删除音效 wav 资源被压缩导致 SoundPool 开文件失败，改为资源不压缩 + 加载失败静默兜底。
- 关于页文案改「作者仓库」，日志改「发给作者」。
- 崩溃日志固定高度内滚动，不再拉长页面（复制仍为全文）。

## v0.1.6 变更

- 关于页加「检测版本更新」实体按钮 + 加速通道（自动最快真测速/gh-proxy/直连/ghfast），仓库地址 github.com/yongziyong/Mochi 可点击。
- 假按键/假开关修复：联网搜索与陪伴模式开关补进默认皮肤；组件下载暂停真停、单飞防并发、完整性校验与重新下载；旧皮肤补组件下载与检测更新入口。
- 生日选择器年份层与日期网格重叠修复；建完角色再点新建角色导航竞态修复。
- 系统音色男女标注 + 变调男声/女声预设多选，选中即试听，保存落库。
- 崩溃/错误日志页：关于页查看/复制/清空，脱敏不记 Key。
- 界面布局协调：通道按钮换行不竖排、设置搜索时不占屏、顶部卡等高、底部入口并组。

## v0.1.5 变更

- 兑换码最高档改为 10000 金币；组件下载入口提至设置主页顶部，离线模型随 Release 一并提供。
- 版本号 0.1.5 / versionCode 5。

## v0.1.4 变更

- 修复启动闪退：`Hilt_AIChatApplication` 父类此前未编译进 APK，启动加载 Application 即崩；现组件类完整生成并核实进 dex。
- 瘦身打包保留 `META-INF/services/*`（协程主线程调度器注册），此前误删同样会闪退。
- 版本号 0.1.4 / versionCode 4，只保留 arm64-v8a 减小包体。

## 构建

```bash
./gradlew :app:assembleDebug
```

- 要求：JDK 21、Android SDK（compileSdk 37、targetSdk 36、minSdk 29）。
- 仓库为文本源码快照：图片、ONNX 模型、AAR/JAR 等二进制资产未随快照存储，CI（`.github/workflows/release.yml`）构建时从上游 GPL-3.0 源码恢复二进制资产后编译、瘦身并发布 Release；本地克隆完整构建请先补齐上游二进制资产。
- 构建脚本中的沙盒适配（手动 javac、本地 Maven 缓存）均为条件启用：对应文件不存在时自动走正规构建，普通环境不受影响。

## 来源与许可

本项目基于开源项目 [AI Pocket Chat](https://github.com/mingchen666/AI-Pocket-Chat) 修改（改名 Mochi、液态玻璃变色、联网查资料、组件下载与加速通道、陪伴模式等），采用 **GNU GPL-3.0** 许可（见 [LICENSE](LICENSE)）：可自由使用、修改、分发，分发修改版必须同样开源。

第三方组件致谢：

| 组件 | 用途 | 许可 |
|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | 离线语音识别 | Apache-2.0 |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | 端侧模型推理 | MIT |
| [bge-small-zh-v1.5](https://huggingface.co/BAAI/bge-small-zh-v1.5) | 中文向量记忆 | MIT |
| [silero-vad](https://github.com/snakers4/silero-vad) | 语音活动检测 | MIT |
| [three.js](https://github.com/mrdoob/three.js) | 世界屏 3D 渲染 | MIT |
| [Haze](https://github.com/chrisbanes/haze) | 毛玻璃效果 | Apache-2.0 |
| [霞鹜文楷 Lite](https://github.com/lxgw/LxgwWenKai-Lite) | 楷体界面字体 | SIL OFL 1.1 |

## 说明

个人学习与自用项目，不提供在线服务；模型服务费用与可用性由所填接口决定，免费额度请留意各平台到期与超量计费规则。
