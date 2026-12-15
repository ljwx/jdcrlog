# jdcrlog

在 KMP 的业务代码里按功能和分区记录日志。Android 输出到 Logcat，调试时可以选择文件或业务数据库。iOS、Desktop JVM、JS 和 Wasm JS 输出到标准控制台。

## 接入

在消费项目的仓库列表中加入 `maven("https://jitpack.io")`。用实际发布的版本替换 `<version>`，按项目类型选择一个坐标。

| 使用位置 | 依赖 |
| --- | --- |
| KMP 的 `commonMain` | `com.github.ljwx.jdcrlog:jdcrlog:<version>` |
| 纯 Android 或已有 Android 模块 | `com.github.ljwx.jdcrlog:jdcrlog-android:<version>` |
| 直接依赖桌面 JVM 产物 | `com.github.ljwx.jdcrlog:jdcrlog-desktop:<version>` |

应用启动时设置一次输出模式。所有实例共享模式和前缀，各自保存默认功能与分区。

```kotlin
import com.jdcr.jdcrlog.JdcrLog
import com.jdcr.jdcrlog.JdcrLogBase

fun startLogging(debug: Boolean) {
    JdcrLogBase.globalLogPrefix = "app"
    JdcrLog.enable(debug)
}

private val downloads = JdcrLogBase().apply { setDefaultTag("download", "wifi") }

fun onDownloadStarted() {
    downloads.i("开始下载")                 // app_download_wifi
    downloads.dF("network", "已连接")       // app_network
    downloads.wT("Transfer", "队列已满")   // Transfer
}
```

普通方法使用实例默认标签，`F` 只使用全局前缀和指定功能，`T` 原样使用调用者的标签。默认前缀为 `jdcr`，默认功能为 `log`。无消息且无异常时跳过输出。只传异常时会输出堆栈。请勿把密钥、凭据或带令牌的链接写入日志。

| 配置 | 控制台 | Android 缓存 |
| --- | --- | --- |
| 首次调用 `enable` 之前 | 静默 | 无 |
| `enable(true)` | VERBOSE 及以上 | DEBUG 及以上 |
| `enable(false)` | INFO 及以上 | 停止收新日志，异步写完旧批次 |

## Android 回查

- 默认写入应用缓存目录下的 `debug/log/log.txt`。每次开启文件缓存后首次写入时，若旧文件超过 1.8 MiB，则保留末尾 850 行。临时文件在同一目录写完再替换原件。
- `JdcrLogUtils.getLatest()` 同步返回 `Result<List<String>>`。从文件头顺序读取，每页最多 100 个物理行，末尾返回空列表。新追加的内容可继续读取。用 `resetReadLine()` 回到开头。建议在 I/O 线程调用。
- 需要数据库回查时，在 Android 入口给 `JdcrLogBase.dbServer` 设置 `IJdcrLogCache`，例如 App 使用的 `JdcrDBFeatLog`。数据库按批接收 `JdcrLogData`，保留完整标签、原有前三段索引、级别、时间、消息、异常与版本字段。数据库读取仍由业务实现负责。
- 调试中改写 `dbServer` 立即切换目标，设为 `null` 回到文件。已接收的批次按顺序写到切换前的目标。相同配置反复调用不会重建定时任务。
- 首条入队后开始计时，文件约 1.25 秒、数据库约 1.5 秒后提交。切换目标或关闭调试会提前提交。调用返回时写入可能尚未完成。进程被强制结束可能丢失未落盘批次。写入失败会告警，该批不自动重试。

## 从 1.3.5-SNAPSHOT 升级

本次保留 `LogBase`、`JdcrLogBase`、`JdcrLog`、日志级别方法、默认参数、Android 的 `setConfig`、`updateDefaultTag`、`dbServer` 和文件读取入口。Android 的 `v`、`vF`、`vT` 继续支持旧命名参数 `message`，跨平台代码统一使用 `msg`。无类型上下文的重载方法引用可显式指定类型，如 `val verbose: (String?) -> Unit = JdcrLog::v`。

前缀更改立即作用于已有实例，旧的 `updateDefaultTag()` 可省略。文件中每次异常只输出一次堆栈。原先静默的非 Android 平台现在会在初始化后输出，请检查共享代码是否记录敏感信息。

本库使用 Kotlin 2.4.21、AGP 9.3.1、Gradle 9.5.0 和 JDK 17 构建。Android 最低 API 24，AAR 保持 JVM 11 字节码。Android 依赖 JdcrDevBase 0.4.5-SNAPSHOT。已用旧 AAR 编译的调用样例验证新版运行兼容性。Kotlin 1.7.20 无法读取新版元数据，仍使用该编译器的项目请先保留原依赖，升级工具链后再切换。

## 维护与验证

- `commonMain` 负责标签、级别过滤和异常格式化。`nonAndroidMain` 统一接入标准控制台。
- `androidMain` 负责 Logcat、批次交接、数据库映射与文件读写。业务数据库和 Android 上下文只在此源集使用。
- Android 主机、桌面测试和示例构建可运行 `./gradlew :jdcrlog:testAndroidHostTest :jdcrlog:desktopTest :app:assembleDebug`。
- 跨端编译可运行 `./gradlew :jdcrlog:compileKotlinIosArm64 :jdcrlog:compileKotlinJs :jdcrlog:compileKotlinWasmJs`。
- 在 macOS 用 `./gradlew -Dmaven.repo.local="$(mktemp -d)" -Pversion=local-check :jdcrlog:publishToMavenLocal` 检查本地发布。发布到 JitPack 后还需用真实版本验证消费端解析。iOS 各目标同时发布原始 `-metadata.jar` 和内容相同的无分类器 JAR，兼容仓库重写的元数据路径。
