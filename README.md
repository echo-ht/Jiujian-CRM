<p align="center">
  <img src="docs/screenshots/launcher.png" width="100" alt="久见的重逢图标，两个人坐在松树下看日落">
</p>

<h1 align="center">久见</h1>

<p align="center"><strong>上次聊到哪儿，下次见面还记得。</strong></p>
<p align="center">Android 个人关系管理 · 离线可用 · 无需注册</p>

<p align="center">
  <a href="https://github.com/echo-ht/Jiujian-CRM/releases/latest/download/jiujian.apk"><strong>下载正式版 APK</strong></a>
  · <a href="#从源码运行">从源码运行</a>
  · <a href="docs/guide.md">使用手册</a>
  · <a href="docs/risks.md">免责声明</a>
  · <a href="https://github.com/echo-ht/Jiujian-CRM/issues/new/choose">反馈问题</a>
  · <a href="CONTRIBUTING.md">参与维护</a>
</p>

<p align="center">
  <a href="https://github.com/echo-ht/Jiujian-CRM/actions/workflows/android.yml"><img src="https://github.com/echo-ht/Jiujian-CRM/actions/workflows/android.yml/badge.svg?branch=main&amp;event=push" alt="Android 主分支构建与测试状态"></a>
</p>

| 今日提醒 | 联系速览 | 关系图谱 |
| :---: | :---: | :---: |
| [![今日页列出待联系的朋友和近期生日](docs/screenshots/today.png)](docs/screenshots/today.png) | [![顾言的联系前速览，记着上次的展览和喝咖啡的偏好](docs/screenshots/profile.png)](docs/screenshots/profile.png) | [![关系图谱高亮张三经沈知夏到顾言的两步路径](docs/screenshots/graph.png)](docs/screenshots/graph.png) |

<p align="center"><sub>2.2.2 功能预览 · 虚构示例数据 · 点击查看原图</sub></p>

## 从一次见面，到下一次联系

和顾言、沈知夏吃完饭，你答应给顾言寄一本摄影集。回家路上，打开久见。

1. **聚餐只记一次。** 把两位朋友都加为参与人，这顿饭就出现在两个人的时间线里。回顾这个月时，仍只算一次见面。
2. **答应的事单独记。** 在顾言的档案里加一条「我答应的」，写上寄书日期。哪怕明天又通了电话，这件事也会一直留在待办里，直到你勾选完成。
3. **下次见面接着聊。** 「今日」提醒你该联系谁。点开顾言的速览，你会看到他爱喝手冲咖啡，也能想起下次要问他看展的感受。

第一次打开，可以点 **「体验示例人脉」→「试记一次消息」**，看看下次联系日期如何顺延 14 天。退出后示例会清空。

## 找人，也能找回一起做过的事

| 你想知道 | 在久见里怎么找 |
| --- | --- |
| 半年没联系的大学同学都有谁？ | 在「人脉」里输入「半年没联系的大学同学」，或用拼音、城市和标签组合筛选。[搜索用法](docs/guide.md#查找联系人) |
| 去上海出差，能约谁见一面？ | 打开离线城市地图，点城市看名单，再从档案查看上次见面的时间和地点。[城市地图](docs/guide.md#城市地图) |
| 谁能帮朋友找到摄影团队？ | 记录朋友能提供和正在寻找的资源。久见列出匹配依据，帮你分别起草征询消息，由你确认双方意愿。[牵线机会](docs/guide.md#牵线机会) |
| 今年和谁见得最多？ | 从年度报告点进月份，回到当时的记录。礼金、借还和互动分开统计。[年度报告](docs/guide.md#年度人脉报告) |

| 年度回顾 | 对话演练 | 谋士计划 |
| :---: | :---: | :---: |
| [![年度人脉报告里的每月互动与常去地点](docs/screenshots/review.png)](docs/screenshots/review.png) | [![项目交付对话演练，比较两种表达并重练一句话](docs/screenshots/practice-chat.png)](docs/screenshots/practice-chat.png) | [![谋士目标页展示门店试点的当前阶段、下一步和完成条件](docs/screenshots/strategy-goal.png)](docs/screenshots/strategy-goal.png) |

## 日常记录与 AI 助手

**离线就能记。** 在「一句话记录」里写下「明天提醒我给顾言打电话」，久见会在本机匹配姓名、日期和事项，等你核对后保存。名片和聊天截图也能在手机上识别。

**开口前先演练。** 接入 AI 后，可以在项目交付前试两种说法。先说「周五一定得交」，再问「周五能先看到哪部分？」看看对方可能有哪些不同的反应。模拟对话不会写进真实互动记录。

**让计划跟着进展走。** 「谋士」支持离线制定计划。接入模型后，可以比较多种方案、从对方视角提出质疑。收到真实反馈，再预览和确认计划变化。久见不会替你发消息。

[配置 AI 助手](docs/guide.md#可选-ai-助手) · [对话演练](docs/guide.md#对话演练) · [谋士与目标](docs/guide.md#谋士与目标)

## 资料放在哪里

- **本机保存**　人脉资料在应用私有目录加密保存，密钥由 Android Keystore 管理。无需读取整本系统通讯录。应用锁、截屏保护、通知数量和来电信息可以分别设置。
- **备份与同步**　可导出加密备份，或选用 WebDAV、S3 兼容存储同步。两台设备改了同一条资料时，可以对照内容再决定保留哪一版。同步口令请另行保管。
- **外部服务**　AI 默认关闭。发送前可核对材料，确认后交给你配置的模型服务处理。聊天截图原图不会发给模型。文字识别使用的 [ML Kit](https://developers.google.com/ml-kit/terms) 会发送使用和性能指标，系统语音输入也可能联网。

> **换机前请注意**　人脉备份不包含谋士目标和反馈。需要迁移时，请另做一次[谋士记忆同步](docs/guide.md#换机与同步谋士记忆)。底线和预算字段仅保存在本机，请自行留存。

## 安装与覆盖升级

在[正式发布页](https://github.com/echo-ht/Jiujian-CRM/releases/latest)下载 **jiujian.apk**。首次安装请核对来源和随附的 SHA256SUMS。已安装原签名 2.2.2 或更新正式版时，先[备份并验证](docs/guide.md#数据管理)，再打开更高版本的 APK 覆盖安装，无需卸载。应用内可通过「我的 → 检查更新」查询新版本。

[2.2.3 更新说明](docs/releases/v2.2.3.md) · [签名校验与安装](docs/guide.md#安装与迁移) · [升级遇到问题](docs/guide.md#安装和升级排查)

## 从源码运行

支持 **Android 8.0 及以上**。准备 JDK 17、Android SDK 35 和一台测试设备或模拟器，即可运行包含完整 AI 助手与谋士功能的调试版。使用在线 AI 时需自行配置模型服务。

```sh
git clone https://github.com/echo-ht/Jiujian-CRM.git
cd Jiujian-CRM
./gradlew installDebug
```

Android Studio 用户可以直接打开项目，选择 app 模块和 debug 变体运行。调试版独立安装，桌面名称为「久见调试版」。[构建与测试说明](docs/development.md) · [版本检查](docs/guide.md#版本检查)

> [!WARNING]
> **请先备份并验证能否恢复。** 试用新构建请使用示例数据。同步会传播删除操作，卸载可能永久移除本机资料。不要为解决签名冲突卸载原应用。

## 项目与维护

久见使用 Kotlin、Jetpack Compose 和 Material 3 开发，已进入长期维护阶段。当前优先处理数据可靠性、系统兼容性和日常使用中的问题。

- **遇到使用异常**　[报告问题](https://github.com/echo-ht/Jiujian-CRM/issues/new?template=bug_report.yml)，请用虚构联系人描述复现步骤。涉及隐私泄露或漏洞时，请[私密报告](SECURITY.md)。
- **想帮忙验证**　从[首次体验、头像和多人互动](CONTRIBUTING.md#第一次参与)中任选一项，或[指出手册中不清楚的地方](https://github.com/echo-ht/Jiujian-CRM/issues/new?template=docs.yml)。
- **准备修复代码**　查看[开发指南](docs/development.md)和[提交说明](CONTRIBUTING.md#提交修改)。

[应用源码](app/src/main/java/app/jiujian/) · [测试用例](app/src/test/java/app/jiujian/) · [持续集成](https://github.com/echo-ht/Jiujian-CRM/actions/workflows/android.yml) · [第三方声明](docs/development.md#数据与组件来源)

## 许可证与免责声明

本项目采用 [MIT 许可证](LICENSE)。允许使用、修改、商用和再分发，请保留版权与许可声明。

**本软件按现状提供，不作任何明示或默示的保证。** 在适用法律允许的最大范围内，作者、版权持有人及贡献者不承担因使用本软件或与本软件有关的其他行为而产生的任何索赔、损害或其他责任。

使用前请阅读[完整免责声明与使用风险](docs/risks.md)，尤其留意个人信息、AI 输出、直接拨号和云同步。
