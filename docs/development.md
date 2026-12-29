# 开发指南

[项目首页](../README.md) · [使用手册](guide.md) · [使用风险与免责声明](risks.md) · [参与维护](../CONTRIBUTING.md) · [持续集成](../.github/workflows/android.yml)

## 从源码运行

安装 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0。将 `ANDROID_HOME` 指向 SDK，或在本地 `local.properties` 中设置 `sdk.dir`。首次构建需要联网下载依赖。地图、农历和拼音索引已随源码提供，无需模型密钥、云存储或发布签名。

```sh
git clone https://github.com/echo-ht/Jiujian-CRM.git
cd Jiujian-CRM
./gradlew testDebugUnitTest lintDebug
./gradlew installDebug
```

最后一步需要连接 Android 8.0 及以上设备或模拟器。也可在 Android Studio 选择 app 模块和 debug 变体运行。Windows 使用 `gradlew.bat`。仅构建调试版可执行 `./gradlew assembleDebug`，产物在 `app/build/outputs/apk/debug/`。

调试版显示为「久见调试版」，使用应用 ID `app.jiujian.debug`，正式版使用 `app.jiujian`。两者各自保存资料。调试签名与正式签名不同，不要卸载原应用来解决签名冲突。发布变体默认未签名，仓库不包含发布凭据。

## 测试

- [单元测试](../app/src/test/java/app/jiujian/)覆盖互动和提醒、备份恢复、同步冲突、AI 请求边界、版本检查及错误处理。号码格式和账号解析的测试使用合成输入，请勿实际联系。
- [设备测试](../app/src/androidTest/java/app/jiujian/)会改写和清空测试应用数据，读取剪贴板并操作系统界面。仅在单独的空白模拟器上执行 `./gradlew connectedDebugAndroidTest`。推荐 API 34、简体中文或英文系统、关闭动画，不安装微信或 QQ。
- 提交和拉取请求运行无发布密钥的检查。维护者可以在 Actions 手动启动模拟器测试。请勿上传包含真实个人信息的截图、日志、备份、密钥或账号。
- 修改更新逻辑时，验证匿名请求、无正式版、服务拒绝、重定向和无效附件。只有含已上传且非空的 `jiujian.apk` 的正式版本才会被识别。衍生版本请在 [Updates.kt](../app/src/main/java/app/jiujian/Updates.kt) 配置自己的更新来源，并同步修改测试。

## 依赖维护

[Dependabot 配置](../.github/dependabot.yml)每月检查 Gradle 依赖的补丁版本和 GitHub Actions 的次版本、补丁版本。两类常规更新各合并为一组，每类最多保留一个待处理的版本更新 PR。审核时请核对上游变更和 Android 检查结果，确认工作流仍固定到完整提交哈希。涉及设备行为的改动需在模拟器上复测。合并不会自动发布 APK。

## 代码入口

| 模块 | 源文件 |
| --- | --- |
| 页面与状态 | [MainActivity](../app/src/main/java/app/jiujian/MainActivity.kt) · [Journal](../app/src/main/java/app/jiujian/Journal.kt) |
| 联系人和互动规则 | [Book](../app/src/main/java/app/jiujian/Book.kt) · [Directory](../app/src/main/java/app/jiujian/Directory.kt) |
| 本机存储与云同步 | [Vault](../app/src/main/java/app/jiujian/Vault.kt) · [Sync](../app/src/main/java/app/jiujian/Sync.kt) |
| AI 提示词与上下文 | [AssistantPrompts](../app/src/main/java/app/jiujian/AssistantPrompts.kt) · [ContextWindow](../app/src/main/java/app/jiujian/ContextWindow.kt) |
| 对话演练与谋士 | [Practice](../app/src/main/java/app/jiujian/Practice.kt) · [Strategy](../app/src/main/java/app/jiujian/Strategy.kt) · [StrategyAI](../app/src/main/java/app/jiujian/StrategyAI.kt) |

## 数据与组件来源

- **地图**　[生成脚本](../tools/atlas.py)固定使用一个提交的 [Natural Earth 公共领域数据](https://www.naturalearthdata.com/about/terms-of-use/)。更新时在项目根目录运行 `python3 tools/atlas.py`，需要 curl 和网络。
- **农历**　[生成脚本](../tools/lunar.py)使用 [lunar-python 1.5.0](https://pypi.org/project/lunar-python/1.5.0/) 计算 2020 至 2051 农历年的月界，保留 [6tail 的 MIT 声明](../licenses/lunar-python.txt)。更新时在独立 Python 环境安装 `lunar-python==1.5.0`，运行 `python3 tools/lunar.py`。
- **拼音**　[生成脚本](../tools/pinyin.py)使用 ICU 70 的 Han-Latin 转写。保留 [ICU 授权声明](../app/src/main/resources/ICU-LICENSE.txt)。
- **文字识别**　名片与聊天截图通过 Google ML Kit 中文模型在设备上识别。使用及分发前请查阅 [ML Kit 条款与隐私说明](https://developers.google.com/ml-kit/terms)。
- **构建与运行依赖**　[Gradle](https://github.com/gradle/gradle/blob/v8.11.1/LICENSE)、[Kotlin](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt)、[AndroidX](https://source.android.com/docs/setup/about/licenses) 和 [OkHttp](https://github.com/square/okhttp/blob/master/LICENSE.txt) 等保留各自的许可。版本见[模块构建文件](../app/build.gradle.kts)。分发二进制前，运行 `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` 核对最终依赖与声明。项目的 MIT 许可证仅涵盖权利人有权许可的内容。

## 维护正式版升级通道

1. 每次发布都要在 [app/build.gradle.kts](../app/build.gradle.kts) 递增 `versionCode` 和三段式 `versionName`。不要用新仓库的 Actions 运行序号作为版本号。保留正式版应用 ID 和原签名，调试版继续使用独立 ID。
2. 在 main 上手动运行 [Android 工作流](https://github.com/echo-ht/Jiujian-CRM/actions/workflows/android.yml)，勾选 `release` 和 `emulator`，在 `upgrade_from` 填写上一正式版标签（如 `v2.2.3`）。核对提交号，等待构建、检查与设备测试通过。下载 unsigned-release 工件并验证校验文件。公开工作流不接触发布密钥。
3. 在受控环境用原签名对该构建的未签名 APK 签名。发布前检查包名、版本、[签名指纹](guide.md#安装与迁移)和升级后的资料。正式附件只选用签名后的 `jiujian.apk` 和重新计算的 `SHA256SUMS`。
4. 将版本标签（例如 `v2.2.3`）指向实际构建提交。核对附件后发布为最新正式版，匿名请求最新发布接口并重新下载、验证 APK。不得将调试包或未签名构建作为正式版发布。

## 覆盖升级回归测试

只想复测升级时，在 main 的手动工作流中填写 `upgrade_from`，取消勾选 `release` 就不会上传构建产物。留空 `upgrade_from` 会跳过升级测试。`emulator` 单独控制 Android 14 调试版测试。

- 旧版本必须来自 main 的提交历史。可填三段式版本标签，或没有标签时填完整的 40 位提交哈希。工作流从源码分别构建两个 release 版本。[准备脚本](../tools/prepare_upgrade.sh)会检查应用 ID、版本名和版本号，再用同一把临时密钥签署两个副本。
- [设备测试](../tools/upgrade_test.py)在空白 Android 8 模拟器上安装旧版，创建虚构联系人 Mira 并记录一次通话。随后覆盖安装新版，检查联系人和通话记录，再强制停止、冷启动并复查。
- 临时密钥仅用于这次测试。发布前仍须核对正式 APK 与上一正式版的签名证书，确认下载附件的校验值。测试范围不含所有历史数据格式、附件恢复和厂商定制系统。
