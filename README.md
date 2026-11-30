# 文件管家（Android 文件管理器）

一个类 ES 文件浏览器的本地文件管理器：存储概览、目录浏览、多选批量操作、压缩解压、搜索、打开/分享/安装。
纯 Kotlin + 原生 View，**零第三方依赖**（连 FileProvider 都用自研 ContentProvider 替代），GitHub Actions 一键出包。

当前版本：**v1.4**

## 功能

**浏览**
- 内部存储 / 外置存储用量条形图（已用、可用、总量）
- 分类快捷入口：内部存储、图片、视频、音频、文档、下载、安装包、压缩包、应用专属目录
- 面包屑路径导航，点任意层级直接跳转
- 目录优先排序，支持按名称 / 大小 / 修改时间 / 类型，升降序可切
- 隐藏文件显示开关（持久化）
- 递归文件名搜索（上限 300 条，后台线程）

**打开方式**
- APK 图标取自包内 `ApplicationInfo`（不是统一占位图标），列表里直接看见应用真实图标与应用名
- 打开任何文件都先弹「选择应用」：列出所有能处理该 MIME 的应用（图标 + 包名），可选「记住」，下次同类型直接用它
- 工具栏「打开方式」可查看/逐条清除已记住的映射

**Root**
- 工具栏「Root 权限」：执行 `su -c id` 真正向系统申请，报告成功 / 无 su / 被拒绝 / 超时
- 只做探测与状态展示，不用 root 修改系统文件

**root 浏览（v1.3）**
- 授权 root 后顶部多出 `/data`、`/system`、`/data/app` 入口，用 `su -c ls -la` 列表系统目录
- 删除 / 重命名 / 新建文件夹 / 复制移动 在 root 目录下走 shell 执行
- 打开系统目录里的文件：先复制到 App 缓存（`su cp` + `chmod 644`），再交给播放器或其他应用

**内置播放器（v1.3）**
- 音视频点开先弹「用哪个应用打开」，第一项是「文件管家内置播放器」
- 支持播放/暂停、进度条拖动、±10 秒、时间显示，音频显示封面占位

**操作**
- 多选（长按进入，单选切换）
- 复制 / 剪切 / 粘贴（跨目录，目录递归复制，同名自动 `(1)` 递增）
- 删除（递归，二次确认）
- 重命名、新建文件夹
- 压缩为 ZIP、解压 ZIP（带 ZipSlip 目录穿越防护）
- 文件属性（路径、MIME、大小、时间、可读可写）
- 打开（按 MIME 分发）、分享、APK 安装

**适配**
- Android 11+ 走 `MANAGE_EXTERNAL_STORAGE`（引导到系统「所有文件访问」设置页授权）
- Android 6~10 走 `READ/WRITE_EXTERNAL_STORAGE` 运行时权限
- Android 13+ 额外声明 `READ_MEDIA_*`，供媒体类文件正常读取
- `minSdk 24` / `targetSdk 35`

## 实现要点

- **零依赖 + 自研 Provider**：`LocalFilesProvider` 用 `content://org.doubao.files.local/ext/<相对路径>` 暴露文件，供打开/分享/安装使用，替代 `androidx.core` 的 FileProvider；只允许访问外部存储根目录之下，越界路径直接 `FileNotFoundException`。
- **列表虚拟化**：`ListView` + `BaseAdapter` + `convertView` 复用，行内 View 用 Holder 缓存，滚动不 inflate。
- **目录枚举在后台**：`Task` 线程池执行 `listFiles` / 搜索 / 复制 / 压缩，主线程只更新 UI；大批量操作有 `ProgressDialog`。
- **操作安全**：复制时校验「源目录是否为目标的祖先」，避免把目录复制进自己内部导致无限递归；解压逐条校验规范化路径。

**媒体分类（v1.4）**
- 图片 / 视频 / 音频走 MediaStore 索引，覆盖 DCIM、Download、各应用写入的媒体目录；索引为空时回退全盘扫描
- 列表显示数量与总占用，排序同样生效

**内置看图（v1.4）**
- 点图片第一项「文件管家内置看图」：双指缩放、拖动、双击复位，大图降采样防 OOM

**文件快传（v1.4，局域网 + 热点）**
- 工具栏「快传」→ 起一个只读 HTTP 服务（8080-8099 自动挑端口），手机开热点或连同一 WiFi 都能用
- 对方浏览器打开 `http://手机IP:端口` 即可浏览、下载；支持 Range，浏览器里能拖进度条看视频
- 可切换共享范围（当前目录 / 整个内部存储）、一键复制地址、把地址发给别人

**已装应用分享（v1.4）**
- 「已装应用」列表：搜索、分享安装包（复制 sourceDir 的 apk 到缓存后 ACTION_SEND）、打开、复制包名、分享应用信息

## 固定签名

`keystore/fileexplorer.jks`（PKCS12，别名 `fileexplorer`）是固定签名，debug 和 release 都用它，所以后续版本可以直接覆盖安装，不会再出现「签名冲突」。

- 证书 SHA-256：`7E:7E:15:0C:AD:A8:FD:8B:7C:61:C7:79:AA:B6:7E:65:0D:07:21:EA:9B:FC:6B:41:13:6E:3B:8A:5C:1B:5A:43`
- 仓库是 public，所以这个 keystore 与其口令是公开的；自己用可以，别拿去上架。

> v1.2 是第一版用这把 key 签的，之前 v1.0/v1.1 是 CI 每次新建的随机调试 key，安装时会提示「签名冲突」，需要先卸载旧版再装 v1.2；之后就不会了。

## 构建

### GitHub Actions
推送到 `main` 或手动 `Run workflow`，完成后在 **Artifacts** 下载 `file-explorer-debug`。

### 本地
Android Studio 打开根目录即可（首次自动生成 Gradle Wrapper），或：

```bash
gradle :app:assembleDebug
```

## 已知限制

- 未做 SD 卡多卷切换（只处理主外置存储 `/storage/emulated/0`）。
- 未做 FTP / SMB / 网盘 / root 提权（ES 的这些能力需要额外依赖或系统权限）。
- Android 11+ 未授予「所有文件访问」时，`Android/data`、`Android/obb` 始终不可读写（系统限制，任何文件管理器都一样）。
- 缩略图/媒体索引未接入，图标按扩展名绘制。
